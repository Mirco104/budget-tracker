package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.bankaccount.BankAccountRepository;
import io.github.mirco104.budget.bankaccount.Iban;
import io.github.mirco104.budget.closing.ClosedMonth;
import io.github.mirco104.budget.closing.ClosedMonthRepository;
import io.github.mirco104.budget.pot.PotLedger.Payment;
import io.github.mirco104.budget.transaction.Transaction;
import io.github.mirco104.budget.transaction.TransactionRepository;
import io.github.mirco104.budget.user.CurrentUser;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * R95: money that lies on another account than it should, and the transfer that brings it there: what was already paid
 * from another account, and an assigned leftover that still lies on the everyday account.
 */
@Service
public class PotRefundService {

    private final PotService potService;
    private final TransactionRepository transactionRepository;
    private final ClosedMonthRepository closedMonthRepository;
    private final BankAccountRepository accountRepository;
    private final CurrentUser currentUser;
    private final Clock clock;

    public PotRefundService(PotService potService, TransactionRepository transactionRepository,
            ClosedMonthRepository closedMonthRepository, BankAccountRepository accountRepository, CurrentUser currentUser,
            Clock clock) {
        this.closedMonthRepository = closedMonthRepository;
        this.accountRepository = accountRepository;
        this.currentUser = currentUser;
        this.potService = potService;
        this.transactionRepository = transactionRepository;
        this.clock = clock;
    }

    public enum Kind {
        REFUND, LEFTOVER
    }

    /**
     * What the account from still owes the account to, with the payments (REFUND, the oldest first) or the month closings
     * (LEFTOVER) behind it.
     */
    public record Refund(Kind kind, BankAccount from, BankAccount to, BigDecimal amount, List<Payment> payments,
            List<ClosedMonth> leftovers) {

        boolean between(long fromId, long toId) {
            return from.getId() == fromId && to.getId() == toId;
        }

        /** Null for an account that is not in the app yet. */
        public boolean between(BankAccount from, BankAccount to) {
            return from != null && to != null && between(from.getId(), to.getId());
        }

        /** "Nicht nötig" */
        void settle() {
            payments.forEach(p -> p.expense().settlePot());
            leftovers.forEach(ClosedMonth::settleMove);
        }

        private void settleBy(long transfer) {
            payments.forEach(p -> p.expense().setPotRefundId(transfer));
            leftovers.forEach(c -> c.setMoveTransferId(transfer));
        }
    }

    /** Everything open up to today: the refunds, the one with the oldest payment first, then the leftovers. */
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
        Stream<Refund> refunds = between.values().stream()
                .map(payments -> new Refund(Kind.REFUND, accountOf(payments.get(0)), payments.get(0).expense().getAccount(),
                        PotLedger.sum(payments.stream().map(Payment::amount)), payments, List.of()));
        return Stream.concat(refunds, leftovers()).toList();
    }

    /** Per account of the goals the leftovers assigned to them, months in the red taken off, from the default account. */
    private Stream<Refund> leftovers() {
        BankAccount everyday = accountRepository.findByOwnerAndDefaultAccountTrue(currentUser.get()).orElseThrow();
        Map<BankAccount, List<ClosedMonth>> byAccount = closedMonthRepository.findByOwner(currentUser.get()).stream()
                .filter(c -> !c.isMoved() && c.getSavingGoal() != null && !c.getSavingGoal().isArchived()
                        && c.getSavingGoal().getAccount() != null
                        && !c.getSavingGoal().getAccount().getId().equals(everyday.getId()))
                .collect(Collectors.groupingBy(c -> c.getSavingGoal().getAccount(), LinkedHashMap::new, Collectors.toList()));
        return byAccount.entrySet().stream()
                .map(e -> new Refund(Kind.LEFTOVER, everyday, e.getKey(),
                        PotLedger.sum(e.getValue().stream().map(ClosedMonth::getAmount)), List.of(), e.getValue()))
                .filter(r -> r.amount().signum() > 0);
    }

    private static BankAccount accountOf(Payment payment) {
        BankAccount left = payment.expense().getPotAccount();
        return left != null ? left : payment.pot().accountAt(payment.expense().getDate());
    }

    /**
     * A transfer over exactly the open sum brings the money there, however it was entered; one that counts as Sparen does
     * not. An imported row whose other side is not in the app yet names it by its IBAN.
     */
    @Transactional
    public void settle(List<Transaction> bookings) {
        List<Refund> open = null;
        for (Transaction booking : bookings) {
            Transaction other = booking.getTransferPeer() != null ? booking.getTransferPeer()
                    : booking.getTransferCounterpart();
            if (!booking.isTransfer() || booking.isSaving() || (other != null && other.isSaving())) {
                continue;
            }
            open = open == null ? open() : open;
            Refund refund = open.stream().filter(r -> brings(booking, other, r)).findFirst().orElse(null);
            if (refund != null) {
                long carrier = other != null && booking.getAmount().signum() > 0 ? other.getId() : booking.getId();
                refund.settleBy(carrier);
                open = open.stream().filter(r -> r != refund).toList();
            }
        }
    }

    private static boolean brings(Transaction booking, Transaction other, Refund refund) {
        boolean out = booking.getAmount().signum() < 0;
        BankAccount own = out ? refund.from() : refund.to();
        BankAccount peer = out ? refund.to() : refund.from();
        return refund.amount().compareTo(booking.getAmount().abs()) == 0
                && own.getId().equals(booking.getAccount().getId())
                && (other != null ? peer.getId().equals(other.getAccount().getId())
                        : peer.getIban() != null && peer.getIban().equals(Iban.normalize(booking.getCounterpartyIban())));
    }

    /** The transfer (one side of it) is gone or another one now: its expenses and leftovers ask again. */
    @Transactional
    public void reopen(Transaction booking) {
        for (Transaction side : new Transaction[] {booking, booking.getTransferPeer(), booking.getTransferCounterpart()}) {
            if (side != null) {
                transactionRepository.findByPotRefundId(side.getId()).forEach(t -> t.setPotRefundId(null));
                closedMonthRepository.findByMoveTransferId(side.getId()).forEach(c -> c.setMoveTransferId(null));
            }
        }
        transactionRepository.flush();
    }
}
