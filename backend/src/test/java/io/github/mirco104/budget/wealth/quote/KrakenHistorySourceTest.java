package io.github.mirco104.budget.wealth.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mirco104.budget.wealth.Valuation.Price;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/** Decision 128: reading the answers of Kraken (fictional examples, nothing is asked) and the pause between requests. */
class KrakenHistorySourceTest {

    @Test
    void findsTheEuroPairOfACoin() {
        String body = "{\"error\": [], \"result\": {"
                + "\"XXBTZEUR\": {\"altname\": \"XBTEUR\", \"wsname\": \"XBT/EUR\", \"base\": \"XXBT\", \"quote\": \"ZEUR\"},"
                + "\"XXBTZUSD\": {\"altname\": \"XBTUSD\", \"wsname\": \"XBT/USD\"},"
                + "\"XETHZEUR\": {\"altname\": \"ETHEUR\", \"wsname\": \"ETH/EUR\"}}}";

        assertThat(KrakenHistorySource.parsePairs(body))
                .containsEntry("XBT", "XXBTZEUR").containsEntry("ETH", "XETHZEUR").hasSize(2);
        assertThat(KrakenHistorySource.base("btc")).isEqualTo("XBT");
        assertThat(KrakenHistorySource.base("Doge")).isEqualTo("XDG");
        assertThat(KrakenHistorySource.base("eth")).isEqualTo("ETH");
    }

    @Test
    void readsTheClosingPriceOnTheLastDayOfEachCandle() {
        long monday = LocalDate.of(2026, 12, 7).atStartOfDay(ZoneOffset.UTC).toEpochSecond();
        String body = "{\"error\": [], \"result\": {\"XXBTZEUR\": ["
                + "[" + monday + ", \"80000.0\", \"81000.0\", \"79000.0\", \"80500.5\", \"80200.0\", \"12.3\", 400]"
                + "], \"last\": " + monday + "}}";

        assertThat(KrakenHistorySource.parseCandles(body, KrakenHistorySource.DAILY))
                .containsExactly(new Price(LocalDate.of(2026, 12, 7), new BigDecimal("80500.5")));
        assertThat(KrakenHistorySource.parseCandles(body, KrakenHistorySource.WEEKLY))
                .containsExactly(new Price(LocalDate.of(2026, 12, 13), new BigDecimal("80500.5")));
    }

    @Test
    void anErrorOfKrakenIsThrown() {
        assertThatThrownBy(() -> KrakenHistorySource.parsePairs("{\"error\": [\"EGeneral:Too many requests\"]}"))
                .hasMessageContaining("Too many requests");
    }

    /** A clock that only moves when told to. */
    static class StepClock extends Clock {
        Instant now = Instant.parse("2026-12-19T10:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    @Test
    void waitsAtLeastTwoSecondsBetweenTwoRequests() {
        StepClock clock = new StepClock();
        List<Duration> slept = new ArrayList<>();
        KrakenHistorySource kraken = new KrakenHistorySource(RestClient.create(), clock, d -> {
            slept.add(d);
            clock.now = clock.now.plus(d);
        });

        kraken.waitTurn();
        assertThat(slept).isEmpty();

        kraken.markRequest();
        clock.now = clock.now.plusMillis(500);
        kraken.waitTurn();
        assertThat(slept).containsExactly(Duration.ofMillis(1500));

        kraken.markRequest();
        clock.now = clock.now.plusSeconds(3);
        kraken.waitTurn();
        assertThat(slept).hasSize(1);
    }

    /** A server that accepts the connection but never answers must not hold the job. */
    @Test
    void givesUpWithoutAnAnswer() throws java.io.IOException {
        try (var silent = new java.net.ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            KrakenHistorySource kraken = new KrakenHistorySource(KrakenHistorySource.client(
                    "http://127.0.0.1:" + silent.getLocalPort(), Duration.ofMillis(200)), Clock.systemUTC(), d -> { });
            org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(Duration.ofSeconds(5), () ->
                    org.assertj.core.api.Assertions.assertThatThrownBy(() -> kraken.history("BTC"))
                            .isInstanceOf(org.springframework.web.client.RestClientException.class));
        }
    }
}
