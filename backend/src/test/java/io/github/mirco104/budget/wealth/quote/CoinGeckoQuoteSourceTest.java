package io.github.mirco104.budget.wealth.quote;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

/** 39d: the free crypto source reads its answers; nothing is fetched in the test. */
class CoinGeckoQuoteSourceTest {

    @Test
    void readsEuroPricesById() {
        Map<String, java.math.BigDecimal> prices = CoinGeckoQuoteSource.parsePrices(
                "{\"bitcoin\": {\"eur\": 82000.5}, \"ethereum\": {\"eur\": 3100}, \"broken\": {}}");

        assertThat(prices).containsOnlyKeys("COINGECKO:bitcoin", "COINGECKO:ethereum");
        assertThat(prices.get("COINGECKO:bitcoin")).isEqualByComparingTo("82000.5");
    }

    @Test
    void findsTheIdOfASymbol() {
        String search = "{\"coins\": [{\"id\": \"wrapped-bitcoin\", \"symbol\": \"WBTC\"}, {\"id\": \"bitcoin\", \"symbol\": \"BTC\"}]}";

        assertThat(CoinGeckoQuoteSource.parseSearch(search, "btc")).isEqualTo("COINGECKO:bitcoin");
        assertThat(CoinGeckoQuoteSource.parseSearch(search, "xyz")).isNull();
    }

    @Test
    void listsTheCoinsOfASearch() {
        String search = "{\"coins\": [{\"id\": \"bitcoin\", \"name\": \"Bitcoin\", \"symbol\": \"BTC\", \"market_cap_rank\": 1}, "
                + "{\"id\": \"bitcoin-cash\", \"name\": \"Bitcoin Cash\", \"symbol\": \"BCH\", \"market_cap_rank\": null}]}";

        assertThat(CoinGeckoQuoteSource.parseHits(search)).containsExactly(
                new QuoteHit("COINGECKO:bitcoin", "Bitcoin", "BTC", null),
                new QuoteHit("COINGECKO:bitcoin-cash", "Bitcoin Cash", "BCH", null));
    }

    /** A server that accepts the connection but never answers must not hold the request. */
    @Test
    void givesUpWithoutAnAnswer() throws IOException {
        try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            CoinGeckoQuoteSource source = new CoinGeckoQuoteSource(
                    "http://127.0.0.1:" + silent.getLocalPort(), "", Duration.ofMillis(200));
            assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
                assertThatThrownBy(() -> source.latest(Set.of("COINGECKO:bitcoin"))).isInstanceOf(RestClientException.class);
                assertThat(source.keyFor(null, "BTC")).isNull();
            });
        }
    }
}
