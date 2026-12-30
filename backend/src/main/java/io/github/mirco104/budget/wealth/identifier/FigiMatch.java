package io.github.mirco104.budget.wealth.identifier;

import io.github.mirco104.budget.wealth.AssetClass;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decision 131 (section 28.5), R108: which kind of text the user entered and which assets the app offers from the hits
 * of OpenFIGI. Plain class without Spring.
 */
public final class FigiMatch {

    public enum Kind { ISIN, WKN, TICKER, NAME }

    /** One listing of OpenFIGI, only the fields the app reads. */
    public record Hit(String name, String ticker, String securityType, String securityType2, String marketSector) {
    }

    /** One asset to choose: name as delivered, class (null when unknown) and the ISIN, WKN or symbol to keep. */
    public record Found(String name, AssetClass assetClass, String code) {
    }

    static final int LIMIT = 10;
    private static final int MIN_NAME = 3;
    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");
    /** Six letters or digits with at least one digit; six letters alone are a symbol. */
    private static final Pattern WKN = Pattern.compile("(?=.*[0-9])[A-Z0-9]{6}");
    /** Longer codes are an ISIN that is not complete yet. */
    private static final Pattern TICKER = Pattern.compile("[A-Z0-9][A-Z0-9./-]{1,7}");
    /** A word of five letters or more, or several words. */
    private static final Pattern WORDS = Pattern.compile("\\p{L}{5,}|\\S+\\s.*\\S");
    /** An ISIN while it is typed, or one with a wrong check digit: the country and the first digit. */
    private static final Pattern ISIN_LIKE = Pattern.compile("[A-Z]{2}[0-9][A-Z0-9]{0,9}");
    private static final String RECEIPT = "Depositary Receipt";
    private static final Set<String> STOCKS = Set.of("Common Stock", "Preferred Stock", RECEIPT);
    private static final Set<String> BOND_SECTORS = Set.of("Govt", "Corp", "Muni");

    private FigiMatch() {
    }

    /** What to ask for a text in the field for the code, in this order until something is found; empty for no question. */
    public static List<Kind> kindsOfCode(String code) {
        String c = normalize(code);
        Kind exact = kind(c);
        if (exact != null) {
            return List.of(exact);
        }
        List<Kind> kinds = new ArrayList<>();
        if (TICKER.matcher(c).matches()) {
            kinds.add(Kind.TICKER);
        }
        if (WORDS.matcher(c).matches()) {
            kinds.add(Kind.NAME);
        }
        return kinds;
    }

    /** The same for a text in the field for the name; an ISIN or WKN is one there too. */
    public static List<Kind> kindsOfName(String name) {
        String n = normalize(name);
        Kind exact = kind(n);
        if (exact != null) {
            return exact == Kind.ISIN ? List.of(exact) : List.of(exact, Kind.NAME);
        }
        return n.length() < MIN_NAME || looksLikeIsin(n) ? List.of() : List.of(Kind.NAME);
    }

    /** Nothing found for it says nothing: the user is still typing the ISIN. */
    public static boolean looksLikeIsin(String text) {
        return ISIN_LIKE.matcher(normalize(text)).matches();
    }

    /** As OpenFIGI writes: capitals, AE, OE, UE and SS for German letters, no other accents ("MUENCHENER", "NESTLE"). */
    public static String normalize(String text) {
        if (text == null) {
            return "";
        }
        String upper = Normalizer.normalize(text.trim(), Normalizer.Form.NFC).replaceAll("\\s+", " ")
                .toUpperCase(Locale.ROOT).replace("Ä", "AE").replace("Ö", "OE").replace("Ü", "UE").replace("ẞ", "SS");
        return Normalizer.normalize(upper, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    /** ISIN (with a valid check digit), WKN or null for anything else. */
    private static Kind kind(String c) {
        if (ISIN.matcher(c).matches()) {
            return checkDigitValid(c) ? Kind.ISIN : null;
        }
        return WKN.matcher(c).matches() ? Kind.WKN : null;
    }

    /**
     * One entry per name and class, because a code has a listing per exchange; receipts of a stock come last. Futures,
     * options and the like are only offered for an ISIN or WKN, there without a class. A word in the field for the code
     * can be a company as well as a symbol, so names that start with it come first.
     */
    public static List<Found> choose(Kind kind, String asked, List<Hit> hits) {
        boolean exact = kind == Kind.ISIN || kind == Kind.WKN;
        boolean word = kind == Kind.TICKER && WORDS.matcher(asked).matches();
        Set<String> seen = new HashSet<>();
        return hits.stream()
                .filter(h -> h.name() != null && !h.name().isBlank())
                .filter(h -> exact || classOf(h) != null)
                .sorted(Comparator.comparing((Hit h) -> word && !normalize(h.name()).startsWith(asked))
                        .thenComparing(h -> RECEIPT.equals(h.securityType2())))
                .filter(h -> seen.add(classOf(h) + ":" + normalize(h.name())))
                .limit(LIMIT)
                .map(h -> new Found(h.name().trim(), classOf(h), kind == Kind.NAME ? h.ticker() : asked))
                .toList();
    }

    private static AssetClass classOf(Hit hit) {
        if (BOND_SECTORS.contains(hit.marketSector())) {
            return AssetClass.BOND;
        }
        if ("ETP".equals(hit.securityType())) {
            return AssetClass.ETF;
        }
        if ("Mutual Fund".equals(hit.securityType2())) {
            return AssetClass.FUND;
        }
        if (STOCKS.contains(hit.securityType2())) {
            return AssetClass.STOCK;
        }
        return null;
    }

    /** Letters count as 10 to 35, then the Luhn check over all digits. */
    private static boolean checkDigitValid(String isin) {
        StringBuilder digits = new StringBuilder();
        for (char ch : isin.toCharArray()) {
            digits.append(Character.isDigit(ch) ? String.valueOf(ch) : String.valueOf(ch - 'A' + 10));
        }
        int sum = 0;
        boolean twice = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int d = digits.charAt(i) - '0';
            if (twice) {
                d *= 2;
                if (d > 9) {
                    d -= 9;
                }
            }
            sum += d;
            twice = !twice;
        }
        return sum % 10 == 0;
    }
}
