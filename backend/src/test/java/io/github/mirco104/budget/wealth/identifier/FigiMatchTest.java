package io.github.mirco104.budget.wealth.identifier;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.AssetClass;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Hit;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Kind;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Proposal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Decision 129: which hit of OpenFIGI and which class the app proposes for an ISIN or WKN. */
class FigiMatchTest {

    private static Hit hit(String exch, String ticker, String type, String type2, String sector) {
        return new Hit("ANLAGE A", ticker, exch, type, type2, sector);
    }

    @Test
    void tellsIsinWknAndNeither() {
        assertThat(FigiMatch.kind("IE00B4L5Y983")).isEqualTo(Kind.ISIN);
        assertThat(FigiMatch.kind(" de0007164600 ")).isEqualTo(Kind.ISIN);
        assertThat(FigiMatch.kind("IE00B4L5Y984")).isNull(); // wrong check digit
        assertThat(FigiMatch.kind("A0RPWH")).isEqualTo(Kind.WKN);
        assertThat(FigiMatch.kind("716460")).isEqualTo(Kind.WKN);
        assertThat(FigiMatch.kind("BITCOI")).isNull(); // six letters are a symbol
        assertThat(FigiMatch.kind("EUNL")).isNull();
        assertThat(FigiMatch.kind("")).isNull();
        assertThat(FigiMatch.kind(null)).isNull();
    }

    @Test
    void prefersXetraThenGermanyThenTheFirst() {
        List<Hit> withXetra = List.of(hit("SW", "SAPX", "Common Stock", "Common Stock", "Equity"),
                hit("GR", "SAPG", "Common Stock", "Common Stock", "Equity"),
                hit("GY", "SAP", "Common Stock", "Common Stock", "Equity"));
        assertThat(FigiMatch.choose(withXetra)).contains(new Proposal("ANLAGE A", AssetClass.STOCK, "SAP"));

        List<Hit> germany = List.of(hit("NA", "IWDA", "ETP", "Mutual Fund", "Equity"),
                hit("GR", "EUNL", "ETP", "Mutual Fund", "Equity"));
        assertThat(FigiMatch.choose(germany)).contains(new Proposal("ANLAGE A", AssetClass.ETF, "EUNL"));

        List<Hit> elsewhere = List.of(hit("US", "ABC", "Common Stock", "Common Stock", "Equity"),
                hit("LN", "ABD", "Common Stock", "Common Stock", "Equity"));
        assertThat(FigiMatch.choose(elsewhere)).contains(new Proposal("ANLAGE A", AssetClass.STOCK, "ABC"));
    }

    @Test
    void mapsTheTypeToAClass() {
        assertThat(FigiMatch.choose(List.of(hit("GR", "OG7T", "Open-End Fund", "Mutual Fund", "Equity"))))
                .contains(new Proposal("ANLAGE A", AssetClass.FUND, "OG7T"));
        assertThat(FigiMatch.choose(List.of(hit("GR", "VOW3", "Preference", "Preferred Stock", "Equity"))))
                .contains(new Proposal("ANLAGE A", AssetClass.STOCK, "VOW3"));
        assertThat(FigiMatch.choose(List.of(hit("GR", "XYZ", "Warrant", "Warrant", "Equity"))))
                .contains(new Proposal("ANLAGE A", null, "XYZ"));
    }

    @Test
    void aBondGetsNoTickerAsSymbol() {
        List<Hit> bond = List.of(hit("ALL GERMAN SE", "DBR 0 02/15/32", "EURO-ZONE", "Govt", "Govt"));
        assertThat(FigiMatch.choose(bond)).contains(new Proposal("ANLAGE A", AssetClass.BOND, null));
        List<Hit> corp = List.of(hit("GR", "XYZ 1 01/01/30", "EURO MTN", "Note", "Corp"));
        assertThat(FigiMatch.choose(corp)).contains(new Proposal("ANLAGE A", AssetClass.BOND, null));
    }

    @Test
    void withoutHitsOrNameNoProposal() {
        assertThat(FigiMatch.choose(List.of())).isEmpty();
        assertThat(FigiMatch.choose(List.of(new Hit(" ", "ABC", "GY", "Common Stock", "Common Stock", "Equity"))))
                .isEmpty();
    }
}
