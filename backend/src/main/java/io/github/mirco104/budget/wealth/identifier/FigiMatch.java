package io.github.mirco104.budget.wealth.identifier;

import io.github.mirco104.budget.wealth.AssetClass;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decision 129 (section 28.5): which kind of code the user entered and which hit of OpenFIGI with which class the
 * app proposes. Plain class without Spring.
 */
public final class FigiMatch {

    public enum Kind { ISIN, WKN }

    /** One hit of the OpenFIGI mapping, only the fields the app reads. */
    public record Hit(String name, String ticker, String exchCode, String securityType, String securityType2,
            String marketSector) {
    }

    /** What the app fills in: the name as delivered, the class (null when unknown) and the ticker (null for bonds). */
    public record Proposal(String name, AssetClass assetClass, String ticker) {
    }

    private static final Pattern ISIN = Pattern.compile("[A-Z]{2}[A-Z0-9]{9}[0-9]");
    /** Six letters or digits with at least one digit; six letters alone are a symbol. */
    private static final Pattern WKN = Pattern.compile("(?=.*[0-9])[A-Z0-9]{6}");
    /** Xetra first, then the German composite, then the order of OpenFIGI. */
    private static final List<String> EXCHANGES = List.of("GY", "GR");
    private static final Set<String> STOCKS = Set.of("Common Stock", "Preferred Stock", "Depositary Receipt");
    private static final Set<String> BOND_SECTORS = Set.of("Govt", "Corp", "Muni");

    private FigiMatch() {
    }

    /** ISIN (with a valid check digit), WKN or null for anything else. */
    public static Kind kind(String code) {
        if (code == null) {
            return null;
        }
        String c = code.trim().toUpperCase(Locale.ROOT);
        if (ISIN.matcher(c).matches()) {
            return checkDigitValid(c) ? Kind.ISIN : null;
        }
        return WKN.matcher(c).matches() ? Kind.WKN : null;
    }

    public static Optional<Proposal> choose(List<Hit> hits) {
        Optional<Hit> best = hits.stream().min(Comparator.comparingInt(FigiMatch::rank));
        return best.filter(h -> h.name() != null && !h.name().isBlank()).map(h -> {
            AssetClass assetClass = classOf(h);
            String ticker = assetClass == AssetClass.BOND || h.ticker() == null || h.ticker().isBlank()
                    ? null : h.ticker();
            return new Proposal(h.name().trim(), assetClass, ticker);
        });
    }

    private static int rank(Hit hit) {
        int index = EXCHANGES.indexOf(hit.exchCode());
        return index < 0 ? EXCHANGES.size() : index;
    }

    private static AssetClass classOf(Hit hit) {
        if (BOND_SECTORS.contains(hit.marketSector())) {
            return AssetClass.BOND;
        }
        if ("ETP".equals(hit.securityType())) {
            return AssetClass.ETF;
        }
        if ("Open-End Fund".equals(hit.securityType())) {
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
