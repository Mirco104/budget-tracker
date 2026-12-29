package io.github.mirco104.budget.suggestion;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Category suggestion, rule R29 from docs/spezifikation.md, section 2. No Spring dependencies. The suggestion comes
 * from the user's own history; it is certain only when the latest entries with the same key agree (decision 41).
 */
public final class CategorySuggester {

    /** How many of the latest matching entries count (R29). */
    static final int LATEST = 10;
    /** The first word must have at least this many letters for rule (3). */
    static final int MIN_FIRST_WORD = 4;

    /**
     * One entry of the history: a transaction with a category (no transfer, R27) or a series. text is the
     * counterparty when it is known, else the description; date is the date or the start date; income is a positive
     * amount; bankCategory is the category or kind the bank gave it (import, R30), else null.
     */
    public record Entry(String text, long categoryId, LocalDate date, boolean income, String bankCategory) {
    }

    /** A category that may be suggested: not archived. */
    public record CategoryData(long id, String name) {
    }

    public record Suggestion(long categoryId, boolean certain) {
    }

    /**
     * A hint of a bank profile (decision 46): a kind that contains the keyword points to the category with the name.
     * Only the profile knows its kinds, so this class stays free of any bank.
     */
    public record KindHint(String keyword, String categoryName) {
    }

    private CategorySuggester() {
    }

    /** The normalized words of a text: lower case, everything but letters is a space, words of 2 letters or more. */
    public static List<String> words(String text) {
        if (text == null) {
            return List.of();
        }
        return Arrays.stream(text.toLowerCase(Locale.GERMAN).split("[^\\p{L}]+"))
                .filter(word -> word.length() >= 2)
                .toList();
    }

    /** R29: the first two normalized words, "" without any word. */
    public static String key(String text) {
        List<String> words = words(text);
        return String.join(" ", words.subList(0, Math.min(2, words.size())));
    }

    private static String firstWord(String text) {
        List<String> words = words(text);
        return words.isEmpty() ? "" : words.getFirst();
    }

    /**
     * R29 for a booking with the text, the sign (income true for a positive amount), the bank category and the kind
     * hints of the bank profile (null and none outside the import). Only categories in the list (not archived) are
     * suggested; history entries of other categories are left out before anything is counted.
     */
    public static Optional<Suggestion> suggest(
            String text, boolean income, String bankCategory, List<KindHint> kindHints, List<Entry> history,
            List<CategoryData> categories) {
        Set<Long> allowed = categories.stream().map(CategoryData::id).collect(Collectors.toSet());
        List<Entry> usable = history.stream()
                .filter(entry -> allowed.contains(entry.categoryId()))
                .sorted(Comparator.comparing(Entry::date).reversed())
                .toList();
        List<Entry> sameSign = usable.stream().filter(entry -> entry.income() == income).toList();

        // R40 replaces the order of R29: (1) sure from the counterparty, (2) the history of the bank category,
        // (3) unsure from the counterparty, (4) the first word, (5) the name of the bank category
        String key = key(text);
        List<Entry> matching = key.isEmpty() ? List.of() : latest(sameSign, entry -> key(entry.text()).equals(key));
        if (!matching.isEmpty() && matching.stream().map(Entry::categoryId).distinct().count() == 1) {
            return Optional.of(new Suggestion(matching.getFirst().categoryId(), true));
        }
        boolean withBank = bankCategory != null && !bankCategory.isBlank();
        if (withBank) {
            List<Entry> sameBankCategory = latest(sameSign,
                    entry -> entry.bankCategory() != null && entry.bankCategory().equalsIgnoreCase(bankCategory.trim()));
            if (!sameBankCategory.isEmpty()) {
                return Optional.of(new Suggestion(mostFrequent(sameBankCategory), false));
            }
        }
        if (!matching.isEmpty()) {
            return Optional.of(new Suggestion(mostFrequent(matching), false));
        }
        String first = firstWord(text);
        if (!key.isEmpty() && first.length() >= MIN_FIRST_WORD) {
            List<Entry> sameFirst = latest(sameSign, entry -> firstWord(entry.text()).equals(first));
            if (!sameFirst.isEmpty()) {
                return Optional.of(new Suggestion(mostFrequent(sameFirst), false));
            }
        }
        if (withBank) {
            return byName(bankCategory, income, kindHints, usable, categories).map(id -> new Suggestion(id, false));
        }
        return Optional.empty();
    }

    // The first LATEST entries (newest first) that match
    private static List<Entry> latest(List<Entry> entries, Predicate<Entry> matches) {
        return entries.stream().filter(matches).limit(LATEST).toList();
    }

    // The most frequent category; on a tie the one of the newest entry (entries are newest first)
    private static long mostFrequent(List<Entry> entries) {
        Map<Long, Integer> counts = new LinkedHashMap<>();
        for (Entry entry : entries) {
            counts.merge(entry.categoryId(), 1, Integer::sum);
        }
        int max = counts.values().stream().max(Integer::compare).orElseThrow();
        return counts.entrySet().stream()
                .filter(count -> count.getValue() == max)
                .findFirst()
                .orElseThrow()
                .getKey();
    }

    // The first kind hint of the profile whose keyword the kind contains, else a category with the same words
    // ("Sonstige Einnahmen" beside "Sonstige Ausgaben"), else one whose first word is the first word of the bank
    // category. If several have that first word, the only one whose entries all have the sign of the booking, or none.
    private static Optional<Long> byName(
            String bankCategory, boolean income, List<KindHint> kindHints, List<Entry> history,
            List<CategoryData> categories) {
        String kind = bankCategory.toUpperCase(Locale.ROOT);
        for (KindHint hint : kindHints) {
            if (kind.contains(hint.keyword().toUpperCase(Locale.ROOT))) {
                return named(hint.categoryName(), categories);
            }
        }
        String first = firstWord(bankCategory);
        if (first.isEmpty()) {
            return Optional.empty();
        }
        List<String> all = words(bankCategory);
        Optional<Long> sameWords = categories.stream()
                .filter(category -> words(category.name()).equals(all))
                .map(CategoryData::id)
                .findFirst();
        if (sameWords.isPresent()) {
            return sameWords;
        }
        List<Long> sameFirst = categories.stream()
                .filter(category -> firstWord(category.name()).equals(first))
                .map(CategoryData::id)
                .toList();
        List<Long> matching = sameFirst.size() <= 1 ? sameFirst
                : sameFirst.stream().filter(id -> onlySign(id, income, history)).toList();
        return matching.size() == 1 ? Optional.of(matching.getFirst()) : Optional.empty();
    }

    // The category has entries and all of them have this sign
    private static boolean onlySign(long categoryId, boolean income, List<Entry> history) {
        List<Entry> entries = history.stream().filter(entry -> entry.categoryId() == categoryId).toList();
        return !entries.isEmpty() && entries.stream().allMatch(entry -> entry.income() == income);
    }

    private static Optional<Long> named(String name, List<CategoryData> categories) {
        return categories.stream()
                .filter(category -> category.name().equalsIgnoreCase(name))
                .map(CategoryData::id)
                .findFirst();
    }
}
