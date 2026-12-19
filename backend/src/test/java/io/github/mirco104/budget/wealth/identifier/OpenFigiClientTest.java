package io.github.mirco104.budget.wealth.identifier;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mirco104.budget.wealth.identifier.FigiMatch.Hit;
import org.junit.jupiter.api.Test;

/** Decision 129: the answer of the OpenFIGI mapping, read into hits. */
class OpenFigiClientTest {

    @Test
    void readsTheHitsOfTheFirstJob() {
        String body = """
                [{"data":[{"figi":"BBG000","name":"ANLAGE A","ticker":"EUNL","exchCode":"GR","compositeFIGI":null,
                "securityType":"ETP","marketSector":"Equity","shareClassFIGI":null,"securityType2":"Mutual Fund",
                "securityDescription":"EUNL"}]}]
                """;
        assertThat(OpenFigiClient.parse(body)).containsExactly(
                new Hit("ANLAGE A", "EUNL", "GR", "ETP", "Mutual Fund", "Equity"));
    }

    @Test
    void noMatchIsEmpty() {
        assertThat(OpenFigiClient.parse("[{\"warning\":\"No identifier found.\"}]")).isEmpty();
        assertThat(OpenFigiClient.parse("[{\"error\":\"Invalid idValue format.\"}]")).isEmpty();
        assertThat(OpenFigiClient.parse("[]")).isEmpty();
    }
}
