package io.github.mirco104.budget.importer;

import io.github.mirco104.budget.bankaccount.Iban;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Transfers between own accounts (R27) and possible duplicates of bookings entered by hand (R30) among the new rows of
 * an import. No Spring dependencies.
 */
public final class ImportMatcher {

    /** Days between a transfer and its counterpart (R27). */
    static final int TRANSFER_DAYS = 3;
    /** Days the money of a Sparrate may arrive after it left (R111), like the tolerance of a term (P5). */
    public static final int TARGET_SIDE_DAYS = 5;
    /** Days between the two sides of a PayPal pair (R27, decision 95). */
    static final int PAYPAL_TRANSFER_DAYS = 10;
    /** The widest distance of a counterpart, for loading the stored bookings around a file. */
    public static final int MAX_TRANSFER_DAYS = Math.max(TRANSFER_DAYS, PAYPAL_TRANSFER_DAYS);
    // Words every PayPal booking or company carries, no sign of the same purchase (decision 95)
    private static final Set<String> COMMON_WORDS = Set.of("paypal", "europe", "gmbh", "einkauf", "aufladung",
            "auszahlung");
    private static final int MIN_WORD = 4;

    /**
     * Decision 95: ACCOUNT is a side on a PayPal account (a row of a PayPal file or a booking on an account with a
     * PayPal source), NAMED a side on another account that names PayPal; a pair of the two may be 10 days apart.
     */
    public enum PayPal { NONE, ACCOUNT, NAMED }
    /** Days between a row and a booking by hand with the same amount (R30). */
    static final int DUPLICATE_DAYS = 2;

    /**
     * A new row of the file; accountId is the own account it goes to, null when a new account is created for it.
     * payPal and description are for the PayPal pair, certainKind for a kind that is a transfer (R27 c).
     */
    public record Row(int index, String source, Long accountId, LocalDate date, BigDecimal amount, String counterpartyIban,
            PayPal payPal, String description, boolean certainKind) {

        public Row(int index, String source, Long accountId, LocalDate date, BigDecimal amount, String counterpartyIban) {
            this(index, source, accountId, date, amount, counterpartyIban, PayPal.NONE, null, false);
        }

        public Row(int index, String source, Long accountId, LocalDate date, String amount, String counterpartyIban) {
            this(index, source, accountId, date, new BigDecimal(amount), counterpartyIban);
        }
    }

    /**
     * A stored single transaction that is no transfer; imported is true when it came from an import. until (R104): the last
     * day the bank may book it, the day of the term for one ticked off before it, else its own day.
     */
    public record Existing(long id, long accountId, LocalDate date, BigDecimal amount, boolean imported, PayPal payPal,
            String description, LocalDate until) {

        public Existing(long id, long accountId, LocalDate date, BigDecimal amount, boolean imported, PayPal payPal,
                String description) {
            this(id, accountId, date, amount, imported, payPal, description, date);
        }

        public Existing(long id, long accountId, LocalDate date, BigDecimal amount, boolean imported) {
            this(id, accountId, date, amount, imported, PayPal.NONE, null);
        }

        /** The same booking with its last day; null leaves it. */
        Existing until(LocalDate day) {
            return day == null ? this : new Existing(id, accountId, date, amount, imported, payPal, description, day);
        }

        /** Days from the days it may be booked on to the given one: 0 within, negative before, positive after them. */
        private long daysTo(LocalDate day) {
            return day.isBefore(date) ? ChronoUnit.DAYS.between(date, day)
                    : day.isAfter(until) ? ChronoUnit.DAYS.between(until, day) : 0;
        }

        /** Days to the nearer end of these days, so of two bookings the one at its own day goes first. */
        private long daysToEnd(LocalDate day) {
            return Math.min(days(day, date), days(day, until));
        }

        public Existing(long id, long accountId, LocalDate date, String amount, boolean imported) {
            this(id, accountId, date, new BigDecimal(amount), imported);
        }
    }

    public record OwnAccount(long id, String iban) {
    }

    /**
     * certain for the IBAN of an own account (R27 a), a kind that is a transfer (R27 c) or a PayPal pair that names the
     * same merchant (decision 95); peerIndex is a row of the file and peerTransactionId a stored booking with the
     * opposite amount (R27 b), at most one of them.
     */
    public record Transfer(boolean certain, Integer peerIndex, Long peerTransactionId) {
    }

    private ImportMatcher() {
    }

    /** R27: the rows that are transfers, by index, without stored transfers as counterparts. */
    public static Map<Integer, Transfer> transfers(List<Row> rows, List<Existing> existing, List<OwnAccount> accounts) {
        return transfers(rows, existing, List.of(), accounts);
    }

    /**
     * R27: the rows that are transfers, by index. existing are the stored bookings that are no transfer; of
     * storedTransfers only those without their other side among them are counterparts (a transfer booked by hand whose
     * other side comes with the file).
     */
    public static Map<Integer, Transfer> transfers(List<Row> rows, List<Existing> existing, List<Existing> storedTransfers,
            List<OwnAccount> accounts) {
        List<Existing> candidates = new java.util.ArrayList<>(existing);
        candidates.addAll(openTransfers(storedTransfers));
        Map<Integer, Boolean> certain = new HashMap<>();
        for (Row row : rows) {
            String iban = Iban.normalize(row.counterpartyIban());
            boolean own = iban != null && accounts.stream()
                    .anyMatch(account -> iban.equals(account.iban()) && !Objects.equals(account.id(), row.accountId()));
            certain.put(row.index(), own || row.certainKind());
        }

        Map<Integer, Integer> rowPeers = new HashMap<>();
        Map<Integer, Long> storedPeers = new HashMap<>();
        Set<Long> usedStored = new HashSet<>();
        // Sorted once and grouped by amount, so only candidates with the opposite amount are compared (in the same order)
        List<Row> sorted = byDate(rows);
        Map<BigDecimal, List<Row>> rowsByAmount = byAmount(sorted, Row::amount);
        Map<BigDecimal, List<Existing>> storedByAmount = byAmount(
                candidates.stream().sorted(Comparator.comparingLong(Existing::id)).toList(), Existing::amount);
        for (Row row : sorted) {
            if (rowPeers.containsKey(row.index())) {
                continue;
            }
            BigDecimal opposite = key(row.amount().negate());
            Row bestRow = null;
            long bestRowDays = Long.MAX_VALUE;
            for (Row other : rowsByAmount.getOrDefault(opposite, List.of())) {
                long days = days(row.date(), other.date());
                if (other.index() != row.index() && !rowPeers.containsKey(other.index())
                        && !other.source().equals(row.source()) && !sameAccount(row, other)
                        && days <= maxDays(row.payPal(), other.payPal()) && days < bestRowDays) {
                    bestRow = other;
                    bestRowDays = days;
                }
            }
            Existing bestStored = null;
            long bestStoredDays = Long.MAX_VALUE;
            for (Existing stored : storedByAmount.getOrDefault(opposite, List.of())) {
                long days = days(row.date(), stored.date());
                if (!usedStored.contains(stored.id()) && !Objects.equals(stored.accountId(), row.accountId())
                        && days <= maxDays(row.payPal(), stored.payPal()) && days < bestStoredDays) {
                    bestStored = stored;
                    bestStoredDays = days;
                }
            }
            // The closest counterpart; on a tie the row of the file
            if (bestRow != null && bestRowDays <= bestStoredDays) {
                rowPeers.put(row.index(), bestRow.index());
                rowPeers.put(bestRow.index(), row.index());
                if (sameMerchant(row.payPal(), row.description(), bestRow.payPal(), bestRow.description())) {
                    certain.put(row.index(), true);
                    certain.put(bestRow.index(), true);
                }
            } else if (bestStored != null) {
                storedPeers.put(row.index(), bestStored.id());
                usedStored.add(bestStored.id());
                if (sameMerchant(row.payPal(), row.description(), bestStored.payPal(), bestStored.description())) {
                    certain.put(row.index(), true);
                }
            }
        }

        Map<Integer, Transfer> result = new LinkedHashMap<>();
        for (Row row : rows) {
            boolean sure = certain.get(row.index());
            Integer peerIndex = rowPeers.get(row.index());
            Long peerTransaction = storedPeers.get(row.index());
            if (sure || peerIndex != null || peerTransaction != null) {
                result.put(row.index(), new Transfer(sure, peerIndex, peerTransaction));
            }
        }
        return result;
    }

    /** R30: per row index the id of a booking by hand with the same amount, at most 2 days away; each one once. */
    public static Map<Integer, Long> possibleDuplicates(List<Row> rows, List<Existing> existing) {
        return possibleDuplicates(rows, existing, List.of(), List.of(), Set.of(), Set.of());
    }

    /** One side of a stored transfer booked with both accounts (27f3); fulfils when it fulfils a term (P5). */
    public record Side(Existing booking, long peerAccountId, boolean fulfils) {

        Side until(LocalDate day) {
            return new Side(booking.until(day), peerAccountId, fulfils);
        }

        /** R111: the money of a Sparrate may arrive a bit later than the two sides of another transfer lie apart. */
        private boolean near(long daysTo) {
            return -daysTo <= TRANSFER_DAYS
                    && daysTo <= (fulfils && booking.amount().signum() > 0 ? TARGET_SIDE_DAYS : TRANSFER_DAYS);
        }
    }

    /**
     * R30 with the sides of the stored transfers booked with both accounts: a row on the account of a side with its
     * amount is a possible duplicate up to 3 days away, as far as the two sides of a transfer may lie apart (R27); on the
     * target account of a Sparrate up to 5 days later (R111). A row
     * with the IBAN of the other side goes first, then one recognized as a transfer, then the closest. A row with the
     * IBAN of somebody else, or that fulfils another term than the transfer, is something else.
     */
    public static Map<Integer, Long> possibleDuplicates(List<Row> rows, List<Existing> existing, List<Side> sides,
            List<OwnAccount> accounts, Set<Integer> transferRows, Set<Integer> fulfillingRows) {
        Map<Integer, Long> result = nearest(rows, existing);
        Map<Long, String> ibans = new HashMap<>();
        accounts.forEach(account -> ibans.put(account.id(), account.iban()));
        record Pair(int index, long id, int rank, long days, long daysToEnd) {
        }
        List<Pair> pairs = new java.util.ArrayList<>();
        for (Row row : byDate(rows)) {
            if (result.containsKey(row.index())) {
                continue;
            }
            String iban = Iban.normalize(row.counterpartyIban());
            for (Side side : sides) {
                Existing booking = side.booking();
                long days = booking.daysTo(row.date());
                if (booking.imported() || !Objects.equals(booking.accountId(), row.accountId())
                        || booking.amount().compareTo(row.amount()) != 0 || !side.near(days)
                        || (side.fulfils() && fulfillingRows.contains(row.index()))) {
                    continue;
                }
                String peerIban = ibans.get(side.peerAccountId());
                boolean peer = iban != null && iban.equals(peerIban);
                // Without the IBAN of the other side only the IBAN of a third own account says for sure it is another
                if (iban != null && !peer && (peerIban != null || ibans.containsValue(iban))) {
                    continue;
                }
                pairs.add(new Pair(row.index(), booking.id(), peer ? 0 : transferRows.contains(row.index()) ? 1 : 2, Math.abs(days),
                        booking.daysToEnd(row.date())));
            }
        }
        Set<Long> used = new HashSet<>();
        pairs.stream().sorted(Comparator.comparingInt(Pair::rank).thenComparingLong(Pair::days)
                .thenComparingLong(Pair::daysToEnd)).forEach(pair -> {
            if (!result.containsKey(pair.index()) && used.add(pair.id())) {
                result.put(pair.index(), pair.id());
            }
        });
        return result;
    }

    private static Map<Integer, Long> nearest(List<Row> rows, List<Existing> existing) {
        Map<Integer, Long> result = new LinkedHashMap<>();
        Set<Long> used = new HashSet<>();
        Map<BigDecimal, List<Existing>> byHand = byAmount(existing.stream()
                .filter(stored -> !stored.imported())
                .sorted(Comparator.comparingLong(Existing::id))
                .toList(), Existing::amount);
        for (Row row : byDate(rows)) {
            Existing best = null;
            long bestDays = Long.MAX_VALUE;
            for (Existing stored : byHand.getOrDefault(key(row.amount()), List.of())) {
                long days = Math.abs(stored.daysTo(row.date()));
                boolean closer = best == null || days < bestDays
                        || (days == bestDays && stored.daysToEnd(row.date()) < best.daysToEnd(row.date()));
                if (!used.contains(stored.id()) && days <= DUPLICATE_DAYS && closer) {
                    best = stored;
                    bestDays = days;
                }
            }
            if (best != null) {
                result.put(row.index(), best.id());
                used.add(best.id());
            }
        }
        return result;
    }

    // R27: the stored transfers without another stored transfer as their other side (opposite amount, another account,
    // at most 3 days; the closest first, each once), because the app does not link the two sides
    private static List<Existing> openTransfers(List<Existing> storedTransfers) {
        List<Existing> sorted = storedTransfers.stream()
                .sorted(Comparator.comparing(Existing::date).thenComparingLong(Existing::id))
                .toList();
        Map<BigDecimal, List<Existing>> byAmount = byAmount(sorted, Existing::amount);
        Set<Long> paired = new HashSet<>();
        for (Existing transfer : sorted) {
            if (paired.contains(transfer.id())) {
                continue;
            }
            Existing best = null;
            long bestDays = Long.MAX_VALUE;
            for (Existing other : byAmount.getOrDefault(key(transfer.amount().negate()), List.of())) {
                long days = days(transfer.date(), other.date());
                if (!paired.contains(other.id()) && other.accountId() != transfer.accountId()
                        && days <= maxDays(transfer.payPal(), other.payPal()) && days < bestDays) {
                    best = other;
                    bestDays = days;
                }
            }
            if (best != null) {
                paired.add(transfer.id());
                paired.add(best.id());
            }
        }
        return sorted.stream().filter(transfer -> !paired.contains(transfer.id())).toList();
    }

    // Decision 95: a side on a PayPal account and a side that names PayPal may be 10 days apart, any other pair 3
    private static int maxDays(PayPal a, PayPal b) {
        return isPayPalPair(a, b) ? PAYPAL_TRANSFER_DAYS : TRANSFER_DAYS;
    }

    private static boolean isPayPalPair(PayPal a, PayPal b) {
        return (a == PayPal.ACCOUNT && b == PayPal.NAMED) || (a == PayPal.NAMED && b == PayPal.ACCOUNT);
    }

    // Decision 95: a PayPal pair whose descriptions share a word of 4 letters or more (R29), not one every PayPal
    // booking carries, names the same merchant
    private static boolean sameMerchant(PayPal a, String first, PayPal b, String second) {
        if (!isPayPalPair(a, b)) {
            return false;
        }
        Set<String> words = new HashSet<>(merchantWords(first));
        return merchantWords(second).stream().anyMatch(words::contains);
    }

    private static List<String> merchantWords(String text) {
        return io.github.mirco104.budget.suggestion.CategorySuggester.words(text).stream()
                .filter(word -> word.length() >= MIN_WORD && !COMMON_WORDS.contains(word))
                .toList();
    }

    // Two sources the user put on the same account are no transfer between accounts
    private static boolean sameAccount(Row a, Row b) {
        return a.accountId() != null && a.accountId().equals(b.accountId());
    }

    // Equal amounts by compareTo (2.50 and 2.5) have the same key
    private static BigDecimal key(BigDecimal amount) {
        return amount.stripTrailingZeros();
    }

    // The items per amount, each list in the order of the given list
    private static <T> Map<BigDecimal, List<T>> byAmount(List<T> items, java.util.function.Function<T, BigDecimal> amount) {
        Map<BigDecimal, List<T>> result = new HashMap<>();
        for (T item : items) {
            result.computeIfAbsent(key(amount.apply(item)), k -> new java.util.ArrayList<>()).add(item);
        }
        return result;
    }

    private static List<Row> byDate(List<Row> rows) {
        return rows.stream().sorted(Comparator.comparing(Row::date).thenComparingInt(Row::index)).toList();
    }

    private static long days(LocalDate a, LocalDate b) {
        return Math.abs(ChronoUnit.DAYS.between(a, b));
    }
}
