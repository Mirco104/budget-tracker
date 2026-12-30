package io.github.mirco104.budget.wealth.identifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import io.github.mirco104.budget.wealth.identifier.FigiMatch.Hit;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Kind;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

/** Decision 131, R108: the answers of the OpenFIGI mapping and search, read into hits. */
class OpenFigiClientTest {

    @Test
    void readsTheHitsOfTheFirstJob() {
        String body = """
                [{"data":[{"figi":"BBG000","name":"ANLAGE A","ticker":"EUNL","exchCode":"GR","compositeFIGI":null,
                "securityType":"ETP","marketSector":"Equity","shareClassFIGI":null,"securityType2":"Mutual Fund",
                "securityDescription":"EUNL"}]}]
                """;
        assertThat(OpenFigiClient.parseFirst(body)).containsExactly(
                new Hit("ANLAGE A", "EUNL", "ETP", "Mutual Fund", "Equity"));
    }

    @Test
    void readsTheHitsOfASearch() {
        assertThat(OpenFigiClient.parse("""
                {"data":[{"name":"ANLAGE A","ticker":"AAA","securityType":"ETP","marketSector":"Equity",
                "securityType2":"Mutual Fund"}],"next":"abc"}
                """)).containsExactly(new Hit("ANLAGE A", "AAA", "ETP", "Mutual Fund", "Equity"));
        assertThat(OpenFigiClient.parse("{\"error\":\"Invalid query.\"}")).isEmpty();
        assertThat(OpenFigiClient.parse("{}")).isEmpty();
    }

    @Test
    void noMatchIsEmpty() {
        assertThat(OpenFigiClient.parseFirst("[{\"warning\":\"No identifier found.\"}]")).isEmpty();
        assertThat(OpenFigiClient.parseFirst("[{\"error\":\"Invalid idValue format.\"}]")).isEmpty();
        assertThat(OpenFigiClient.parseFirst("[]")).isEmpty();
    }

    /** A server that accepts the connection but never answers must not hold the request. */
    @Test
    void givesUpWithoutAnAnswer() throws IOException {
        try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            OpenFigiClient client = new OpenFigiClient(
                    "http://127.0.0.1:" + silent.getLocalPort(), Duration.ofMillis(200));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThatThrownBy(() -> client.ask(Kind.WKN, "A0RPWH")).isInstanceOf(RestClientException.class));
        }
    }
}
