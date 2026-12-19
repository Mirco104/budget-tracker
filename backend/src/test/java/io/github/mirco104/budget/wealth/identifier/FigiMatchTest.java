package io.github.mirco104.budget.wealth.identifier;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.AssetClass;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Hit;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Kind;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Proposal;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Decision 129: which name and class the app proposes for an ISIN or WKN from the hits of OpenFIGI. */
class FigiMatchTest {

    private static Hit hit(String type, String type2, String sector) {
        return new Hit("ANLAGE A", type, type2, sector);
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
    void mapsTheKindToAClass() {
        assertThat(FigiMatch.choose(List.of(hit("ETP", "Mutual Fund", "Equity"))))
                .contains(new Proposal("ANLAGE A", AssetClass.ETF));
        assertThat(FigiMatch.choose(List.of(hit("Open-End Fund", "Mutual Fund", "Equity"))))
                .contains(new Proposal("ANLAGE A", AssetClass.FUND));
        assertThat(FigiMatch.choose(List.of(hit("Common Stock", "Common Stock", "Equity"))))
                .contains(new Proposal("ANLAGE A", AssetClass.STOCK));
        assertThat(FigiMatch.choose(List.of(hit("Preference", "Preferred Stock", "Equity"))))
                .contains(new Proposal("ANLAGE A", AssetClass.STOCK));
        assertThat(FigiMatch.choose(List.of(hit("EURO-ZONE", "Govt", "Govt"))))
                .contains(new Proposal("ANLAGE A", AssetClass.BOND));
        assertThat(FigiMatch.choose(List.of(hit("EURO MTN", "Note", "Corp"))))
                .contains(new Proposal("ANLAGE A", AssetClass.BOND));
        assertThat(FigiMatch.choose(List.of(hit("Warrant", "Warrant", "Equity"))))
                .contains(new Proposal("ANLAGE A", null));
    }

    @Test
    void takesTheFirstHitWithAName() {
        List<Hit> hits = List.of(new Hit(" ", "ETP", "Mutual Fund", "Equity"),
                new Hit("ANLAGE B ", "Common Stock", "Common Stock", "Equity"));
        assertThat(FigiMatch.choose(hits)).contains(new Proposal("ANLAGE B", AssetClass.STOCK));
        assertThat(FigiMatch.choose(List.of())).isEmpty();
    }
}
