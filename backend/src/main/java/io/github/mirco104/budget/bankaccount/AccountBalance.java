package io.github.mirco104.budget.bankaccount;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Rule P11 from docs/spezifikation.md, section 19: the app balance of an account is the last balance from the bank
 * plus all bookings of the account after it (transfers included); without one the sum of all bookings. On the day of the
 * balance the order of entering decides (R109, section 31): {@link Statement#contains} is the one rule for every place. A
 * new balance from the bank shows the difference to the app balance on its day; the difference is not booked. P12: the
 * lower limit and the expected balance.
 * No Spring dependencies.
 */
public final class AccountBalance {

    /**
     * A booking of the account; amount with sign (R11). order: the place in the order of entering (its id), 0 for one of
     * the bank, which a balance of its day always contains (R109).
     */
    public record Entry(LocalDate date, BigDecimal amount, long order) {

        public Entry(LocalDate date, BigDecimal amount) {
            this(date, amount, 0);
        }
    }

    /** Whether the account of a balance is a depot with holdings (Bestand, R72), and whether they have its day (R43). */
    public enum Holdings {
        NONE, OTHER_DAY, SAME_DAY
    }

    /** A balance from the bank on its day; order: the last booking entered before it (R109). */
    public record Statement(LocalDate date, BigDecimal amount, Holdings holdings, long order) {

        public Statement(LocalDate date, BigDecimal amount) {
            this(date, amount, Holdings.NONE);
        }

        public Statement(LocalDate date, BigDecimal amount, Holdings holdings) {
            this(date, amount, holdings, 0);
        }

        /** R109: whether the amount has the booking in it: from a day before, or of the same day and entered before. */
        public boolean contains(Entry entry) {
            return entry.date().isBefore(date) || (entry.date().equals(date) && entry.order() <= order);
        }
    }

    /** Ticket #135: a balance from the bank with the app balance on its day and the difference (P11). */
    public record Reconciled(Statement statement, BigDecimal appBalance, BigDecimal difference) {
    }

    private AccountBalance() {
    }

    /** App balance at the end of the day; statement is the last one on or before the day, null without one. */
    public static BigDecimal balance(Statement statement, List<Entry> entries, LocalDate day) {
        BigDecimal sum = statement == null ? BigDecimal.ZERO : statement.amount();
        for (Entry entry : entries) {
            boolean contained = statement != null && statement.contains(entry);
            if (!contained && !entry.date().isAfter(day)) {
                sum = sum.add(entry.amount());
            }
        }
        return sum.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * R36 (stage 2): what was spent variably in a month, from the differences (P11) of the balances on its last day of
     * all everyday accounts: the negated sum. A positive sum means more was on the accounts than expected; then amount
     * is that surplus and moreThanExpected is set (variable spending 0).
     */
    public record Variable(BigDecimal amount, boolean moreThanExpected) {
    }

    /** R36: null without a balance on the last day of the month. */
    public static Variable variable(List<BigDecimal> differences) {
        if (differences.isEmpty()) {
            return null;
        }
        BigDecimal sum = differences.stream().reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
        return sum.signum() > 0 ? new Variable(sum, true) : new Variable(sum.negate(), false);
    }

    /** P12: the lower limit of the mode; null when there is none (OFF, or CUSTOM without an amount). */
    public static BigDecimal limit(LowerLimitMode mode, BigDecimal custom) {
        return switch (mode) {
            case OFF -> null;
            case ZERO -> BigDecimal.ZERO;
            case CUSTOM -> custom;
        };
    }

    /** P12: the expected balance: the balance today plus the open terms of the month on the account (with sign). */
    public static BigDecimal expected(BigDecimal balance, List<BigDecimal> openTerms) {
        return openTerms.stream().reduce(balance, BigDecimal::add).setScale(2, RoundingMode.HALF_UP);
    }

    /** P12: a balance lies below a limit; never without a limit. */
    public static boolean below(BigDecimal balance, BigDecimal limit) {
        return limit != null && balance.compareTo(limit) < 0;
    }

    /**
     * E22 (R43): two balances in a row whose bookings do not add up; amount = newer − (older + bookings between). It
     * counts from day on: the day after the older balance, in a depot with holdings the day of the newer one.
     */
    public record Gap(LocalDate day, LocalDate until, BigDecimal amount) {
    }

    /**
     * E22 (R43, for the Auswertung and the history of the wealth, R63): the balance at the end of the day from the
     * nearest balance from the bank: on its day that plus the bookings entered after it (R109); before the next one that
     * minus the bookings after the day it contains; after the newest one that plus the bookings after it (P11). A depot with holdings never counts back, always on from the
     * balance before (without one the sum of the bookings): the app does not know what the money bought (decision 153).
     * Null without any balance.
     */
    public static BigDecimal fromNearest(List<Statement> statements, List<Entry> entries, LocalDate day) {
        if (statements.isEmpty()) {
            return null;
        }
        List<Statement> sorted = sorted(statements);
        Statement next = sorted.stream().filter(s -> !s.date().isBefore(day)).findFirst().orElse(null);
        if (next != null && next.date().equals(day)) {
            return balance(next, entries, day);
        }
        if (next == null || next.holdings() != Holdings.NONE) {
            Statement previous = sorted.stream().filter(s -> s.date().isBefore(day)).reduce((a, b) -> b).orElse(null);
            return balance(previous, entries, day);
        }
        BigDecimal sum = next.amount();
        for (Entry entry : entries) {
            if (entry.date().isAfter(day) && next.contains(entry)) {
                sum = sum.subtract(entry.amount());
            }
        }
        return sum.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * R63 (decision 150): the balance of a past day for the wealth, counted like in the Auswertung (fromNearest); an
     * account without any balance from the bank is the sum of its bookings (P11). Today it is the app balance.
     */
    public static BigDecimal inHistory(List<Statement> statements, List<Entry> entries, LocalDate day) {
        return statements.isEmpty() ? balance(null, entries, day) : fromNearest(statements, entries, day);
    }

    /**
     * E22 (R43): every balance that can be checked against the bookings, oldest first, with amount 0 where they add up:
     * each one with a balance before it. The day of holdings is no check, its purchases are not booked (decision 153).
     */
    public static List<Gap> checks(List<Statement> statements, List<Entry> entries) {
        List<Gap> checks = new ArrayList<>();
        Statement previous = null;
        for (Statement statement : sorted(statements)) {
            if (previous != null && statement.holdings() != Holdings.SAME_DAY) {
                checks.add(new Gap(statement.holdings() == Holdings.NONE ? previous.date().plusDays(1) : statement.date(),
                        statement.date(), difference(previous, entries, statement)));
            }
            previous = statement;
        }
        return checks;
    }

    /** E22 (R43): the gaps, oldest first; none where the bookings add up. */
    public static List<Gap> gaps(List<Statement> statements, List<Entry> entries) {
        return checks(statements, entries).stream().filter(g -> g.amount().signum() != 0).toList();
    }

    private static List<Statement> sorted(List<Statement> statements) {
        return statements.stream().sorted(Comparator.comparing(Statement::date)).toList();
    }

    /** P11: bank balance minus the app balance when it was entered, from the statement before it. */
    public static BigDecimal difference(Statement previous, List<Entry> entries, Statement bank) {
        return bank.amount().subtract(before(previous, entries, bank)).setScale(2, RoundingMode.HALF_UP);
    }

    /** The app balance to compare a balance from the bank with: without what was entered after it (R109). */
    private static BigDecimal before(Statement previous, List<Entry> entries, Statement bank) {
        return balance(previous, entries.stream().filter(bank::contains).toList(), bank.date());
    }

    /**
     * Ticket #135: every balance from the bank, newest first, each with the app balance on its day from the statement
     * before it and the difference, as when it was entered (P11).
     */
    public static List<Reconciled> history(List<Statement> statements, List<Entry> entries) {
        List<Statement> sorted = statements.stream().sorted(Comparator.comparing(Statement::date)).toList();
        List<Reconciled> history = new ArrayList<>();
        Statement previous = null;
        for (Statement statement : sorted) {
            BigDecimal app = before(previous, entries, statement);
            history.add(new Reconciled(statement, app, difference(previous, entries, statement)));
            previous = statement;
        }
        return history.reversed();
    }

    /**
     * R36: the differences of the balances of one account dated in the month, each against the balance before it;
     * from is the day of the balance before the first one, to the day of the last one (both null when the month has no
     * balance with one before it). start is the day of the very first balance of the account when it lies in the month
     * (the start, P11), else null.
     */
    public record Period(List<BigDecimal> differences, LocalDate from, LocalDate to, LocalDate start) {
    }

    /**
     * R36 (23.11.2026): a balance on any day of the month counts, not only on the last day. The very first balance of
     * an account is its start (P11) and measures no spending.
     */
    public static Period inMonth(java.time.YearMonth month, List<Statement> statements, List<Entry> entries) {
        List<Statement> sorted = statements.stream().sorted(Comparator.comparing(Statement::date)).toList();
        List<BigDecimal> differences = new ArrayList<>();
        LocalDate from = null;
        LocalDate to = null;
        LocalDate start = null;
        Statement previous = null;
        for (Statement statement : sorted) {
            if (previous == null && java.time.YearMonth.from(statement.date()).equals(month)) {
                start = statement.date();
            }
            if (previous != null && java.time.YearMonth.from(statement.date()).equals(month)) {
                if (differences.isEmpty()) {
                    from = previous.date();
                }
                differences.add(difference(previous, entries, statement));
                to = statement.date();
            }
            previous = statement;
        }
        return new Period(differences, from, to, start);
    }
}
