package io.github.mirco104.budget.bankaccount;

import java.util.Arrays;
import java.util.Collection;
import java.util.Locale;
import java.util.stream.Collectors;

/** R112: short name and color of a bank the user has not chosen. Plain class without Spring dependencies. */
public final class BankMark {

    /** The app has six colors for banks, 0 to 5. */
    public static final int COLORS = 6;

    private BankMark() {
    }

    /** The initials of the first two words, of a single word its first two letters. */
    public static String shortName(String name) {
        String[] words = Arrays.stream(name.split("[^\\p{L}\\p{N}]+")).filter(w -> !w.isEmpty()).toArray(String[]::new);
        if (words.length == 0) {
            return "?";
        }
        String mark = words.length == 1 ? first(words[0], 2)
                : Arrays.stream(words).limit(2).map(w -> first(w, 1)).collect(Collectors.joining());
        String upper = mark.toUpperCase(Locale.GERMAN);
        // "ß" becomes two letters
        return first(upper, 3);
    }

    /** The first color no bank has yet; with all of them taken the one the fewest banks have. */
    public static int nextColor(Collection<Integer> taken) {
        long[] count = new long[COLORS];
        taken.forEach(color -> count[color]++);
        int next = 0;
        for (int color = 1; color < COLORS; color++) {
            if (count[color] < count[next]) {
                next = color;
            }
        }
        return next;
    }

    // By code points, so no character is cut in half
    private static String first(String text, int length) {
        return text.codePoints().limit(length).collect(StringBuilder::new, StringBuilder::appendCodePoint,
                StringBuilder::append).toString();
    }
}
