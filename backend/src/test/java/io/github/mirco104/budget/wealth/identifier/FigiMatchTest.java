package io.github.mirco104.budget.wealth.identifier;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.AssetClass;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Found;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Hit;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Kind;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** Decision 131, R108: what the app asks for a typed text and which assets it offers from the hits of OpenFIGI. */
class FigiMatchTest {

    private static Hit hit(String type, String type2, String sector) {
        return new Hit("ANLAGE A", "AAA", type, type2, sector);
    }

    private static Hit etf(String name, String ticker) {
        return new Hit(name, ticker, "ETP", "Mutual Fund", "Equity");
    }

    @Test
    void tellsWhatACodeIs() {
        assertThat(FigiMatch.kindsOfCode("IE00B4L5Y983")).containsExactly(Kind.ISIN);
        assertThat(FigiMatch.kindsOfCode(" de0007164600 ")).containsExactly(Kind.ISIN);
        assertThat(FigiMatch.kindsOfCode("A0RPWH")).containsExactly(Kind.WKN);
        assertThat(FigiMatch.kindsOfCode("716460")).containsExactly(Kind.WKN);
        assertThat(FigiMatch.kindsOfCode("eunl")).containsExactly(Kind.TICKER);
        // a word can be a symbol or a name, several words are a name
        assertThat(FigiMatch.kindsOfCode("Apple")).containsExactly(Kind.TICKER, Kind.NAME);
        assertThat(FigiMatch.kindsOfCode("core msci world")).containsExactly(Kind.NAME);
    }

    @Test
    void asksNothingForAnIncompleteCode() {
        assertThat(FigiMatch.kindsOfCode("IE00B4L5Y984")).isEmpty(); // wrong check digit
        assertThat(FigiMatch.kindsOfCode("IE00B4L5Y")).isEmpty();
        assertThat(FigiMatch.kindsOfCode("E")).isEmpty();
        assertThat(FigiMatch.kindsOfCode("")).isEmpty();
        assertThat(FigiMatch.kindsOfCode(null)).isEmpty();
    }

    @Test
    void tellsWhatANameIs() {
        assertThat(FigiMatch.kindsOfName("SAP")).containsExactly(Kind.NAME);
        assertThat(FigiMatch.kindsOfName("IE00B4L5Y983")).containsExactly(Kind.ISIN);
        assertThat(FigiMatch.kindsOfName("Welt60")).containsExactly(Kind.WKN, Kind.NAME);
        assertThat(FigiMatch.kindsOfName("SA")).isEmpty();
        assertThat(FigiMatch.kindsOfName(null)).isEmpty();
    }

    // Decision 221
    @Test
    void asksWithoutUmlautsAndAccents() {
        assertThat(FigiMatch.normalize(" Münchener  Rück ")).isEqualTo("MUENCHENER RUECK");
        assertThat(FigiMatch.normalize("Mu\u0308nchener")).isEqualTo("MUENCHENER"); // u with a combining diaeresis
        assertThat(FigiMatch.normalize("Größe Ähre Öl Nestlé")).isEqualTo("GROESSE AEHRE OEL NESTLE");
    }

    @Test
    void knowsAnIsinThatIsNotFinished() {
        assertThat(FigiMatch.looksLikeIsin("IE00B4")).isTrue();
        assertThat(FigiMatch.looksLikeIsin("IE00B4L5Y984")).isTrue();
        assertThat(FigiMatch.looksLikeIsin("EUNL")).isFalse();
        assertThat(FigiMatch.looksLikeIsin("ZZZZ99")).isFalse();
        assertThat(FigiMatch.kindsOfName("IE00B4L5Y")).isEmpty();
    }

    @Test
    void putsNamesThatStartWithTheWordFirst() {
        List<Hit> hits = List.of(etf("FONDS X", "ANLAGE"), etf("ANLAGE A", "ANLAGE"));

        assertThat(FigiMatch.choose(Kind.TICKER, "ANLAGE", hits)).extracting(Found::name)
                .containsExactly("ANLAGE A", "FONDS X");
        // a short code is a symbol, the order of OpenFIGI stays
        assertThat(FigiMatch.choose(Kind.TICKER, "ANL", hits)).extracting(Found::name)
                .containsExactly("FONDS X", "ANLAGE A");
    }

    @Test
    void mapsTheKindToAClass() {
        assertThat(classOf(hit("ETP", "Mutual Fund", "Equity"))).isEqualTo(AssetClass.ETF);
        assertThat(classOf(hit("Open-End Fund", "Mutual Fund", "Equity"))).isEqualTo(AssetClass.FUND);
        assertThat(classOf(hit("Fund of Funds", "Mutual Fund", "Equity"))).isEqualTo(AssetClass.FUND);
        assertThat(classOf(hit("Common Stock", "Common Stock", "Equity"))).isEqualTo(AssetClass.STOCK);
        assertThat(classOf(hit("Preference", "Preferred Stock", "Equity"))).isEqualTo(AssetClass.STOCK);
        assertThat(classOf(hit("EURO-ZONE", "Govt", "Govt"))).isEqualTo(AssetClass.BOND);
        assertThat(classOf(hit("EURO MTN", "Note", "Corp"))).isEqualTo(AssetClass.BOND);
        assertThat(classOf(hit("Warrant", "Warrant", "Equity"))).isNull();
    }

    private static AssetClass classOf(Hit hit) {
        return FigiMatch.choose(Kind.WKN, "A0RPWH", List.of(hit)).getFirst().assetClass();
    }

    @Test
    void offersEachNameOnceAndKeepsTheTypedCode() {
        List<Hit> hits = List.of(etf(" ", "AAA"), etf("ANLAGE A ", "AAA"), etf("Anlage A", "AAB"), etf("ANLAGE B", "AAA"));

        assertThat(FigiMatch.choose(Kind.TICKER, "AAA", hits)).containsExactly(
                new Found("ANLAGE A", AssetClass.ETF, "AAA"), new Found("ANLAGE B", AssetClass.ETF, "AAA"));
        assertThat(FigiMatch.choose(Kind.ISIN, "IE00B4L5Y983", hits)).extracting(Found::code)
                .containsOnly("IE00B4L5Y983");
    }

    @Test
    void takesTheSymbolOfTheHitForAName() {
        assertThat(FigiMatch.choose(Kind.NAME, "ANLAGE", List.of(etf("ANLAGE A", "AAA"), etf("ANLAGE B", "BBB"))))
                .extracting(Found::code).containsExactly("AAA", "BBB");
    }

    @Test
    void leavesOutFuturesAndPutsReceiptsLast() {
        List<Hit> hits = List.of(new Hit("AKTIE A", "AF=1", "SINGLE STOCK FUTURE", "Future", "Equity"),
                new Hit("AKTIE A-ADR", "AADR", "ADR", "Depositary Receipt", "Equity"),
                new Hit("AKTIE A", "AKA", "Common Stock", "Common Stock", "Equity"));

        assertThat(FigiMatch.choose(Kind.NAME, "AKTIE A", hits)).extracting(Found::code).containsExactly("AKA", "AADR");
    }

    @Test
    void offersAtMostTen() {
        List<Hit> hits = IntStream.range(0, 30).mapToObj(i -> etf("ANLAGE " + i, "A" + i)).toList();

        assertThat(FigiMatch.choose(Kind.NAME, "ANLAGE", hits)).hasSize(10);
    }
}
