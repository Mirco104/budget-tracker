package io.github.mirco104.budget.transaction;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.closing.ClosedMonthRepository;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.transaction.SavingFlow.Side;
import io.github.mirco104.budget.user.User;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** R92: Gespart of a period, netto with sign: the transfers that count as Sparen (R49) and the assigned leftovers (R93). */
@Service
public class SavingService {

    /**
     * What was saved at once, with sign: a transfer with its carrying booking (R49), or without one the leftover of a
     * month assigned to a saving goal (R93), on its last day.
     */
    public record Saved(Transaction carrier, LocalDate date, BigDecimal amount, SavingGoal goal) {
    }

    private final TransactionRepository transactionRepository;
    private final ClosedMonthRepository closedMonthRepository;

    public SavingService(TransactionRepository transactionRepository, ClosedMonthRepository closedMonthRepository) {
        this.transactionRepository = transactionRepository;
        this.closedMonthRepository = closedMonthRepository;
    }

    /** R92: without the transfers for a reserve, whose monthly shares count instead (R89). */
    @Transactional(readOnly = true)
    public List<Saved> savedBetween(User owner, LocalDate from, LocalDate to) {
        Stream<Saved> transfers = transactionRepository.findSavingBetween(owner, from, to).stream()
                .filter(t -> t.getReserveItemKey() == null)
                .map(SavingService::of)
                .filter(Objects::nonNull);
        Stream<Saved> leftovers = closedMonthRepository.findByOwnerOrderByMonth(owner).stream()
                .filter(closed -> closed.getSavingGoal() != null)
                .map(closed -> new Saved(null, YearMonth.from(closed.getMonth()).atEndOfMonth(), closed.getAmount(),
                        closed.getSavingGoal()))
                .filter(saved -> !saved.date().isBefore(from) && !saved.date().isAfter(to));
        return Stream.concat(transfers, leftovers).toList();
    }

    /**
     * R49, E23: the saving amount of a booking that counts as Sparen, or null when the other side of its transfer carries
     * it. The outflow carries a transfer, without one the inflow; the other side is the pair (27f3), else the
     * counterpart of an import (ticket #238), else unknown.
     */
    public static Saved of(Transaction t) {
        if (!t.isSaving()) {
            return null;
        }
        Transaction other = t.getTransferPeer() != null ? t.getTransferPeer() : t.getTransferCounterpart();
        if (t.getAmount().signum() > 0 && (t.getTransferPeer() != null
                || (other != null && other.isSaving() && other.getAmount().signum() < 0))) {
            return null;
        }
        // E31: a chosen direction wins; older bookings follow the accounts
        if (t.getSavingWithdrawal() != null) {
            BigDecimal amount = t.getAmount().abs();
            return new Saved(t, t.getDate(), t.getSavingWithdrawal() ? amount.negate() : amount, t.getSavingGoal());
        }
        Side to;
        if (t.getAmount().signum() < 0) {
            to = other != null ? side(t, other.getAccount()) : SavingFlow.unknownTarget(side(t, t.getAccount()));
        } else {
            to = side(t, t.getAccount());
        }
        return new Saved(t, t.getDate(), SavingFlow.amount(t.getAmount(), to), t.getSavingGoal());
    }

    // Money for a saving goal is set aside on the account of the goal, also on an everyday account (R87)
    private static Side side(Transaction t, BankAccount account) {
        SavingGoal goal = t.getSavingGoal();
        boolean goalAccount = goal != null && goal.getAccount() != null && account != null
                && goal.getAccount().getId().equals(account.getId());
        return goalAccount ? Side.SET_ASIDE : SavingFlow.side(account == null ? null : account.getRole());
    }
}
