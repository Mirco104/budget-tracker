package io.github.mirco104.budget.wealth.quote;

import io.github.mirco104.budget.common.OutgoingRequests;
import io.github.mirco104.budget.wealth.AssetClass;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 39d: crypto prices in euro from the free CoinGecko API (Demo plan or keyless, attribution required). Off unless
 * QUOTES_COINGECKO_ENABLED=true; an optional demo key goes in QUOTES_COINGECKO_KEY. Asked only with coin ids.
 */
@Component
@ConditionalOnProperty(name = "app.quotes.coingecko.enabled", havingValue = "true")
public class CoinGeckoQuoteSource implements QuoteSource {

    static final String PREFIX = "COINGECKO:";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient client;

    @Autowired
    public CoinGeckoQuoteSource(@Value("${app.quotes.coingecko.key:}") String key) {
        this("https://api.coingecko.com/api/v3", key, Duration.ofSeconds(5));
    }

    CoinGeckoQuoteSource(String baseUrl, String key, Duration timeout) {
        RestClient.Builder builder = RestClient.builder().baseUrl(baseUrl)
                .requestFactory(OutgoingRequests.within(timeout));
        if (!key.isBlank()) {
            builder.defaultHeader("x-cg-demo-api-key", key);
        }
        this.client = builder.build();
    }

    @Override
    public String name() {
        return "CoinGecko";
    }

    @Override
    public boolean supports(AssetClass assetClass) {
        return assetClass == AssetClass.CRYPTO;
    }

    @Override
    public String keyFor(String isin, String symbol) {
        if (symbol == null || symbol.isBlank()) {
            return null;
        }
        try {
            String body = client.get().uri(b -> b.path("/search").queryParam("query", symbol).build())
                    .retrieve().body(String.class);
            return body == null ? null : parseSearch(body, symbol);
        } catch (RestClientException e) {
            return null;
        }
    }

    @Override
    public boolean owns(String key) {
        return key.startsWith(PREFIX);
    }

    @Override
    public List<QuoteHit> search(String query) {
        String body = client.get().uri(b -> b.path("/search").queryParam("query", query).build())
                .retrieve().body(String.class);
        return body == null ? List.of() : parseHits(body);
    }

    @Override
    public Map<String, BigDecimal> latest(Set<String> keys) {
        String ids = keys.stream().filter(k -> k.startsWith(PREFIX)).map(k -> k.substring(PREFIX.length()))
                .collect(Collectors.joining(","));
        if (ids.isEmpty()) {
            return Map.of();
        }
        String body = client.get()
                .uri(b -> b.path("/simple/price").queryParam("ids", ids).queryParam("vs_currencies", "eur").build())
                .retrieve().body(String.class);
        return body == null ? Map.of() : parsePrices(body);
    }

    /** {"bitcoin": {"eur": 82000.5}} -> COINGECKO:bitcoin = 82000.5; entries without a euro price are left out. */
    static Map<String, BigDecimal> parsePrices(String body) {
        Map<String, BigDecimal> prices = new HashMap<>();
        for (Map.Entry<String, JsonNode> entry : JSON.readTree(body).properties()) {
            JsonNode eur = entry.getValue().get("eur");
            if (eur != null && eur.isNumber() && eur.decimalValue().signum() > 0) {
                prices.put(PREFIX + entry.getKey(), eur.decimalValue());
            }
        }
        return prices;
    }

    /** The first coin of a search whose symbol is the given one, as key; null without one. */
    static String parseSearch(String body, String symbol) {
        JsonNode coins = JSON.readTree(body).get("coins");
        if (coins == null) {
            return null;
        }
        String wanted = symbol.trim().toLowerCase(Locale.ROOT);
        for (JsonNode coin : coins) {
            JsonNode s = coin.get("symbol");
            JsonNode id = coin.get("id");
            if (s != null && id != null && s.asString().toLowerCase(Locale.ROOT).equals(wanted)) {
                return PREFIX + id.asString();
            }
        }
        return null;
    }

    /** The coins of a search in CoinGecko's order (best first), at most ten. */
    static List<QuoteHit> parseHits(String body) {
        JsonNode coins = JSON.readTree(body).get("coins");
        List<QuoteHit> hits = new ArrayList<>();
        if (coins == null) {
            return hits;
        }
        for (JsonNode coin : coins) {
            JsonNode id = coin.get("id");
            if (id == null || hits.size() == 10) {
                continue;
            }
            hits.add(new QuoteHit(PREFIX + id.asString(), text(coin, "name"), text(coin, "symbol"), null));
        }
        return hits;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }
}
