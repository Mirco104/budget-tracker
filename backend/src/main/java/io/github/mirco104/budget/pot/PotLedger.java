package io.github.mirco104.budget.pot;

import io.github.mirco104.budget.bankaccount.BankAccount;
import io.github.mirco104.budget.goal.SavingGoal;
import io.github.mirco104.budget.plan.PlanCalculator;
import io.github.mirco104.budget.plan.PlannedItem;
import io.github.mirco104.budget.plan.ReserveMode;
import io.github.mirco104.budget.plan.TermService;
import io.github.mirco104.budget.transaction.Transaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * The saving goals and reserves of a user with their calculated entries (R88, R89), loaded once per request by
 * PotService. Everything that shows or counts money set aside reads it from here.
 */
public final class PotLedger {

    public enum PotKind {
        GOAL, RESERVE
    }

    /** What money is set aside for: a saving goal (goal) or the reserve of an item (reserve), never both. */
    public record Pot(PotKind kind, SavingGoal goal, Reserve reserve, List<PotCalculator.Entry> entries,
            PotCalculator.Result result) {

        public String name() {
            return goal != null ? goal.getName() : reserve.item().getName();
        }

        public BigDecimal standAt(LocalDate day) {
            return result.standAt(day);
        }

        /** R94: the account its money lies on, null for none in the app; the one of a reserve is that of the day. */
        public BankAccount accountAt(LocalDate day) {
            return goal != null ? goal.getAccount() : reserve.at(YearMonth.from(day)).reserveLocation();
        }
    }

    /** The versions of an item with a reserve, oldest first; item is the one of the current month, else the next or last. */
    public record Reserve(UUID itemKey, List<PlannedItem> versions, PlannedItem item) {

        /** The version of the month, else the next one, else the last one. */
        public PlannedItem at(YearMonth month) {
            return versions.stream().filter(v -> v.getValidTo() == null || !v.getValidTo().isBefore(month))
                    .findFirst().orElse(versions.get(versions.size() - 1));
        }

        /** R89: whether money is set aside for the item in the month. */
        public boolean appliesIn(YearMonth month) {
            return versions.stream().anyMatch(v -> hasReserve(v) && PlanCalculator.validIn(v.data(), month));
        }

        /** Whether the item goes on in the month or later; the money of an ended one is free again. */
        boolean goesOnFrom(YearMonth month) {
            return versions.stream()
                    .anyMatch(v -> hasReserve(v) && (v.getValidTo() == null || !v.getValidTo().isBefore(month)));
        }
    }

    /** What an expense is paid from (R90) with the paid amount, without sign. */
    public record Payment(Transaction expense, Pot pot, BigDecimal amount) {
    }

    private final Map<Long, Pot> goals;
    private final Map<UUID, Pot> reserves;
    private final Map<Long, Payment> payments;
    private final Map<Long, SavingGoal> goalOfTransfer;
    private final List<TermService.Evaluated> terms;

    PotLedger(Map<Long, Pot> goals, Map<UUID, Pot> reserves, Map<Long, Payment> payments,
            Map<Long, SavingGoal> goalOfTransfer, List<TermService.Evaluated> terms) {
        this.goals = goals;
        this.reserves = reserves;
        this.payments = payments;
        this.goalOfTransfer = goalOfTransfer;
        this.terms = terms;
    }

    /** R89: a rare expense whose monthly share is set aside. */
    public static boolean hasReserve(PlannedItem item) {
        return item.isRareExpense() && item.getReserveMode() != ReserveMode.NONE;
    }

    public Pot goal(long id) {
        return goals.get(id);
    }

    /** The saving goals the user sees, by name (R96: without the archived ones). */
    public List<Pot> goals() {
        return goals.values().stream().filter(p -> !p.goal().isArchived()).toList();
    }

    public Pot reserve(UUID itemKey) {
        return reserves.get(itemKey);
    }

    /** The reserves of items that apply in the month, by name. */
    public List<Pot> reservesIn(YearMonth month) {
        return reserves.values().stream().filter(p -> p.reserve().appliesIn(month)).toList();
    }

    /** The reserves of items that go on from the month on, by name. */
    public List<Pot> reservesFrom(YearMonth month) {
        return reserves.values().stream().filter(p -> p.reserve().goesOnFrom(month)).toList();
    }

    /** R90: what pays the booking, null for one from the monthly budget. */
    public Payment payment(Transaction booking) {
        return payments.get(booking.getId());
    }

    /** R90: what the budget has to pay of the booking, with sign. */
    public BigDecimal fromBudget(Transaction booking) {
        Payment payment = payment(booking);
        return payment == null ? booking.getAmount() : booking.getAmount().add(payment.amount());
    }

    public Stream<Payment> payments() {
        return payments.values().stream();
    }

    /** R91: the saving goal a transfer (either side) or the booking of a Sparrate is for, null without one. */
    public SavingGoal goalOf(Transaction transfer) {
        return goalOfTransfer.get(transfer.getId());
    }

    /** The terms of all items up to the last day of the ledger with their status. */
    public List<TermService.Evaluated> terms() {
        return terms;
    }

    /** R92: what the reserves got in the month. */
    public BigDecimal setAsideFor(YearMonth month) {
        return sum(reserves.values().stream().map(p -> p.result().setAsideIn(month)));
    }

    /** R92: what saving goals and reserves paid of the expenses of the month. */
    public BigDecimal paidIn(YearMonth month) {
        return sum(payments.values().stream().filter(p -> YearMonth.from(p.expense().getDate()).equals(month))
                .map(Payment::amount));
    }

    /** R94: what lies on the account for the goals and the reserves that go on, at the end of the day. */
    public BigDecimal setAsideOn(long accountId, LocalDate day) {
        return sum(onAccount(accountId, day).map(p -> p.standAt(day)));
    }

    public Stream<Pot> onAccount(long accountId, LocalDate day) {
        return Stream.concat(goals().stream(), reservesFrom(YearMonth.from(day)).stream())
                .filter(p -> p.accountAt(day) != null && p.accountAt(day).getId() == accountId);
    }

    static BigDecimal sum(Stream<BigDecimal> amounts) {
        return amounts.reduce(BigDecimal.ZERO.setScale(2), BigDecimal::add);
    }

    static final Comparator<PlannedItem> BY_START = Comparator.comparing(PlannedItem::getValidFrom);
}
