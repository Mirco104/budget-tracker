package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.pot.PotLedger.Payment;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** R95: money that lies on one account but was already paid from another one, and the transfer that brings it back. */
@Service
public class PotRefundService {

    private final PotService potService;
    private final TransactionRepository transactionRepository;
    private final Clock clock;

    public PotRefundService(PotService potService, TransactionRepository transactionRepository, Clock clock) {
        this.potService = potService;
        this.transactionRepository = transactionRepository;
        this.clock = clock;
    }

    /** What the account from still owes the account to, with the payments behind it, the oldest first. */
    public record Refund(BankAccount from, BankAccount to, BigDecimal amount, List<Payment> payments) {

        boolean between(long fromId, long toId) {
            return from.getId() == fromId && to.getId() == toId;
        }

        /** Null for an account that is not in the app yet. */
        public boolean between(BankAccount from, BankAccount to) {
            return from != null && to != null && between(from.getId(), to.getId());
        }
    }

    /** The open refunds up to today, the one with the oldest payment first. */
    @Transactional(readOnly = true)
    public List<Refund> open() {
        return open(potService.load());
    }

    List<Refund> open(PotLedger ledger) {
        LocalDate today = LocalDate.now(clock);
        Map<String, List<Payment>> between = ledger.payments()
                .filter(p -> p.amount().signum() > 0 && !p.expense().isPotSettled() && !p.expense().getDate().isAfter(today))
                .filter(p -> accountOf(p) != null && !accountOf(p).getId().equals(p.expense().getAccount().getId()))
                .sorted(Comparator.comparing((Payment p) -> p.expense().getDate()).thenComparing(p -> p.expense().getId()))
                .collect(Collectors.groupingBy(p -> accountOf(p).getId() + ">" + p.expense().getAccount().getId(),
                        LinkedHashMap::new, Collectors.toList()));
        return between.values().stream()
                .map(payments -> new Refund(accountOf(payments.get(0)), payments.get(0).expense().getAccount(),
                        PotLedger.sum(payments.stream().map(Payment::amount)), payments))
                .toList();
    }

    private static BankAccount accountOf(Payment payment) {
        return payment.pot().accountAt(payment.expense().getDate());
    }

    /**
     * A transfer over exactly the open sum brings the money back, however it was entered; one that counts as Sparen does
     * not. Each booking is one side of a transfer or something else.
     */
    @Transactional
    public void settle(List<Transaction> bookings) {
        List<Refund> open = null;
        for (Transaction booking : bookings) {
            Transaction other = booking.getTransferPeer() != null ? booking.getTransferPeer()
                    : booking.getTransferCounterpart();
            if (!booking.isTransfer() || other == null || booking.isSaving() || other.isSaving()) {
                continue;
            }
            Transaction out = booking.getAmount().signum() < 0 ? booking : other;
            Transaction in = out == booking ? other : booking;
            open = open == null ? open() : open;
            Refund refund = open.stream()
                    .filter(r -> r.between(out.getAccount().getId(), in.getAccount().getId())
                            && r.amount().compareTo(out.getAmount().abs()) == 0)
                    .findFirst().orElse(null);
            if (refund != null) {
                refund.payments().forEach(p -> p.expense().setPotRefundId(out.getId()));
                open = open.stream().filter(r -> r != refund).toList();
            }
        }
    }

    /** The transfer (one side of it) is gone or another one now: its expenses ask again. */
    @Transactional
    public void reopen(Transaction booking) {
        for (Transaction side : new Transaction[] {booking, booking.getTransferPeer(), booking.getTransferCounterpart()}) {
            if (side != null) {
                transactionRepository.findByPotRefundId(side.getId()).forEach(t -> t.setPotRefundId(null));
            }
        }
        transactionRepository.flush();
    }
}
