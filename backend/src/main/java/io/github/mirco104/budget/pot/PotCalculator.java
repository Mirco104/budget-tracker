package io.github.mirco104.budget.pot;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * R88, R89 (section 30): the stand of a saving goal or a reserve from its entries, its history and what it pays of each
 * expense. Nothing of it is booked, so it is right again as soon as a booking changes. No Spring dependencies.
 */
public final class PotCalculator {

    /** What an entry is; SHARE is the monthly share of a reserve (R89), the others are those of a saving goal. */
    public enum Kind {
        OPENING, RATE, TRANSFER, LEFTOVER, SHARE, MANUAL, TAKEN_OVER, PAYMENT
    }

    /**
     * One entry: amount with sign, for a payment what the expense costs, without sign. cap is the amount of one payment
     * up to which a share fills the reserve, for a payment of before section 30 what was really paid (R97), else null.
     * transactionId names the booking, if any; order sorts the
     * entries of one kind on one day.
     */
    public record Entry(LocalDate date, Kind kind, BigDecimal amount, BigDecimal cap, Long transactionId, long order) {

        /** R89: the share of a month, on its first day. */
        public static Entry share(YearMonth month, BigDecimal monthly, BigDecimal payment) {
            return new Entry(month.atDay(1), Kind.SHARE, monthly, payment, null, 0);
        }

        // What a payment takes when there is enough
        private BigDecimal wanted() {
            return cap != null ? cap : amount;
        }

        // R88: on one day first what comes in, then the changes by hand, then what goes out, the expenses last
        private int phase() {
            return switch (kind) {
                case PAYMENT -> 3;
                case MANUAL, TAKEN_OVER -> 1;
                default -> amount.signum() < 0 ? 2 : 0;
            };
        }
    }

    /** An entry with what it really moved, with sign, rounded. */
    public record Line(Entry entry, BigDecimal amount) {
    }

    /** The entries in their order with the stand after each of them (full precision) and the parts of the payments. */
    public static final class Result {

        private final List<Line> lines;
        private final List<BigDecimal> stands;
        private final Map<YearMonth, BigDecimal> shares;
        private final Map<Long, BigDecimal> covered;

        private Result(List<Line> lines, List<BigDecimal> stands, Map<YearMonth, BigDecimal> shares,
                Map<Long, BigDecimal> covered) {
            this.lines = lines;
            this.stands = stands;
            this.shares = shares;
            this.covered = covered;
        }

        /** Oldest first. */
        public List<Line> lines() {
            return lines;
        }

        /** The stand at the end of the day. */
        public BigDecimal standAt(LocalDate day) {
            BigDecimal stand = BigDecimal.ZERO;
            for (int i = 0; i < lines.size() && !lines.get(i).entry().date().isAfter(day); i++) {
                stand = stands.get(i);
            }
            return money(stand);
        }

        /** What is paid of the expense, 0 for one that is not paid from here. */
        public BigDecimal covered(long transactionId) {
            return covered.getOrDefault(transactionId, money(BigDecimal.ZERO));
        }

        /** R92: the monthly share the reserve got in the month. */
        public BigDecimal setAsideIn(YearMonth month) {
            return money(shares.getOrDefault(month, BigDecimal.ZERO));
        }
    }

    private PotCalculator() {
    }

    public static Result of(List<Entry> entries) {
        List<Line> lines = new ArrayList<>();
        List<BigDecimal> stands = new ArrayList<>();
        Map<YearMonth, BigDecimal> shares = new HashMap<>();
        Map<Long, BigDecimal> covered = new HashMap<>();
        BigDecimal stand = BigDecimal.ZERO;
        for (Entry entry : sorted(entries)) {
            BigDecimal moved = switch (entry.kind()) {
                case SHARE -> entry.amount().min(entry.cap().subtract(stand)).max(BigDecimal.ZERO);
                // Rounded here, so an expense is paid in whole cents
                case PAYMENT -> money(entry.wanted().min(stand)).negate();
                default -> entry.amount().max(stand.negate());
            };
            stand = stand.add(moved).max(BigDecimal.ZERO);
            if (entry.kind() == Kind.SHARE) {
                shares.merge(YearMonth.from(entry.date()), moved, BigDecimal::add);
            }
            if (entry.kind() == Kind.PAYMENT) {
                // What was paid before stays paid, whatever the stand is now (R97)
                covered.put(entry.transactionId(), entry.cap() != null ? money(entry.cap()) : moved.negate());
            }
            lines.add(new Line(entry, money(moved)));
            stands.add(stand);
        }
        return new Result(List.copyOf(lines), stands, shares, covered);
    }

    /**
     * "Stand ändern" (R88) and the take-over (R97): the amount with sign that an entry by hand on the day needs so that
     * the day ends with the wanted stand. What goes out on the day comes after it.
     */
    public static BigDecimal difference(List<Entry> entries, LocalDate day, BigDecimal wanted) {
        if (of(entries).standAt(day).compareTo(money(wanted)) == 0) {
            return money(BigDecimal.ZERO);
        }
        BigDecimal out = BigDecimal.ZERO;
        List<Entry> before = new ArrayList<>();
        for (Entry entry : entries) {
            if (entry.date().equals(day) && entry.phase() > 1) {
                out = out.add(entry.kind() == Kind.PAYMENT ? entry.wanted() : entry.amount().abs());
            } else {
                before.add(entry);
            }
        }
        return money(wanted.add(out).subtract(of(before).standAt(day)));
    }

    /**
     * Decision 165: the amount before every other entry with which the day ends with the wanted stand, so past payments
     * stay covered; null when there is none, because entries were cut at 0 on the way.
     */
    public static BigDecimal start(List<Entry> entries, LocalDate day, BigDecimal wanted) {
        BigDecimal start = wanted;
        LocalDate first = day;
        for (Entry entry : entries) {
            if (!entry.date().isAfter(day)) {
                start = entry.kind() == Kind.PAYMENT ? start.add(entry.wanted()) : start.subtract(entry.amount());
                first = entry.date().isBefore(first) ? entry.date() : first;
            }
        }
        List<Entry> all = new ArrayList<>(entries);
        all.add(new Entry(first, Kind.TAKEN_OVER, start, null, null, 0));
        return start.signum() > 0 && of(all).standAt(day).compareTo(money(wanted)) == 0 ? money(start) : null;
    }

    private static List<Entry> sorted(List<Entry> entries) {
        return entries.stream()
                .sorted(Comparator.comparing(Entry::date).thenComparing(Entry::phase).thenComparing(Entry::kind)
                        .thenComparing(Entry::order))
                .toList();
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.HALF_UP);
    }
}
