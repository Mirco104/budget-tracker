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

/** Decision 131: the answer of the OpenFIGI mapping, read into hits. */
class OpenFigiClientTest {

    @Test
    void readsTheHitsOfTheFirstJob() {
        String body = """
                [{"data":[{"figi":"BBG000","name":"ANLAGE A","ticker":"EUNL","exchCode":"GR","compositeFIGI":null,
                "securityType":"ETP","marketSector":"Equity","shareClassFIGI":null,"securityType2":"Mutual Fund",
                "securityDescription":"EUNL"}]}]
                """;
        assertThat(OpenFigiClient.parse(body)).containsExactly(
                new Hit("ANLAGE A", "ETP", "Mutual Fund", "Equity"));
    }

    @Test
    void noMatchIsEmpty() {
        assertThat(OpenFigiClient.parse("[{\"warning\":\"No identifier found.\"}]")).isEmpty();
        assertThat(OpenFigiClient.parse("[{\"error\":\"Invalid idValue format.\"}]")).isEmpty();
        assertThat(OpenFigiClient.parse("[]")).isEmpty();
    }

    /** A server that accepts the connection but never answers must not hold the request. */
    @Test
    void givesUpWithoutAnAnswer() throws IOException {
        try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            OpenFigiClient client = new OpenFigiClient(
                    "http://127.0.0.1:" + silent.getLocalPort(), Duration.ofMillis(200));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    assertThatThrownBy(() -> client.map(Kind.WKN, "A0RPWH")).isInstanceOf(RestClientException.class));
        }
    }
}
