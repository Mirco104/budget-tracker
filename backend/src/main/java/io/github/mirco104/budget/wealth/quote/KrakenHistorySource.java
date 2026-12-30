package io.github.mirco104.budget.wealth.quote;

import io.github.mirco104.budget.common.OutgoingRequests;
import io.github.mirco104.budget.wealth.Valuation.Price;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Decision 128: past prices of coins in euro from the public OHLC data of the exchange Kraken, without a key. Off
 * unless QUOTES_KRAKEN_ENABLED=true. At most 720 candles per request: daily candles reach about two years back, weekly
 * ones further. At least two seconds between two requests (Kraken asks for one); the pair list is asked once a day.
 */
@Component
@ConditionalOnProperty(name = "app.quotes.kraken.enabled", havingValue = "true")
public class KrakenHistorySource implements HistorySource {

    static final Duration PAUSE = Duration.ofSeconds(2);
    static final int DAILY = 1440;
    static final int WEEKLY = 10080;
    /** Kraken's own names of some coins. */
    private static final Map<String, String> ALIASES = Map.of("BTC", "XBT", "DOGE", "XDG");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Waits the given time; replaced in tests. */
    interface Sleeper {
        void sleep(Duration duration) throws InterruptedException;
    }

    private final RestClient client;
    private final Clock clock;
    private final Sleeper sleeper;
    private Instant lastRequest;
    private Map<String, String> pairs;
    private LocalDate pairsOn;

    @Autowired
    public KrakenHistorySource() {
        this(client("https://api.kraken.com/0/public", Duration.ofSeconds(10)), Clock.systemUTC(),
                d -> Thread.sleep(d.toMillis()));
    }

    static RestClient client(String baseUrl, Duration timeout) {
        return RestClient.builder().baseUrl(baseUrl).requestFactory(OutgoingRequests.within(timeout)).build();
    }

    KrakenHistorySource(RestClient client, Clock clock, Sleeper sleeper) {
        this.client = client;
        this.clock = clock;
        this.sleeper = sleeper;
    }

    @Override
    public String name() {
        return "Kraken";
    }

    @Override
    public String origin() {
        return "KRAKEN";
    }

    @Override
    public synchronized Optional<History> history(String symbol) {
        String pair = pairs().get(base(symbol));
        if (pair == null) {
            return Optional.empty();
        }
        List<Price> daily = parseCandles(get("/OHLC?pair=" + pair + "&interval=" + DAILY), DAILY);
        List<Price> weekly = parseCandles(get("/OHLC?pair=" + pair + "&interval=" + WEEKLY), WEEKLY);
        return Optional.of(new History(pair, daily, weekly));
    }

    /** The name of a coin at Kraken, e.g. btc -> XBT. */
    static String base(String symbol) {
        String s = symbol == null ? "" : symbol.trim().toUpperCase(Locale.ROOT);
        return ALIASES.getOrDefault(s, s);
    }

    private Map<String, String> pairs() {
        LocalDate today = LocalDate.now(clock);
        if (pairs == null || !today.equals(pairsOn)) {
            pairs = parsePairs(get("/AssetPairs"));
            pairsOn = today;
        }
        return pairs;
    }

    private String get(String path) {
        waitTurn();
        try {
            String body = client.get().uri(path).retrieve().body(String.class);
            if (body == null) {
                throw new IllegalStateException("Leere Antwort");
            }
            return body;
        } finally {
            markRequest();
        }
    }

    /** Sleeps until at least two seconds have passed since the last request. */
    void waitTurn() {
        if (lastRequest == null) {
            return;
        }
        Duration left = PAUSE.minus(Duration.between(lastRequest, clock.instant()));
        if (!left.isNegative() && !left.isZero()) {
            try {
                sleeper.sleep(left);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Unterbrochen", e);
            }
        }
    }

    void markRequest() {
        lastRequest = clock.instant();
    }

    /** {"result": {"XXBTZEUR": {"wsname": "XBT/EUR", ...}}} -> XBT = XXBTZEUR; only pairs against euro. */
    static Map<String, String> parsePairs(String body) {
        Map<String, String> found = new HashMap<>();
        for (Map.Entry<String, JsonNode> entry : result(body).properties()) {
            JsonNode ws = entry.getValue().get("wsname");
            if (ws == null || !ws.isString()) {
                continue;
            }
            String[] parts = ws.asString().split("/");
            if (parts.length == 2 && parts[1].equals("EUR")) {
                found.putIfAbsent(parts[0], entry.getKey());
            }
        }
        return found;
    }

    /**
     * {"result": {"XXBTZEUR": [[time, open, high, low, close, ...], ...], "last": ...}} -> the closing price on the
     * last day of each candle (time is its start in UTC).
     */
    static List<Price> parseCandles(String body, int minutes) {
        List<Price> prices = new ArrayList<>();
        long days = minutes / 1440;
        for (Map.Entry<String, JsonNode> entry : result(body).properties()) {
            if (!entry.getValue().isArray()) {
                continue;
            }
            for (JsonNode candle : entry.getValue()) {
                if (candle.size() < 5) {
                    continue;
                }
                LocalDate start = Instant.ofEpochSecond(candle.get(0).asLong()).atZone(ZoneOffset.UTC).toLocalDate();
                BigDecimal close = new BigDecimal(candle.get(4).asString());
                prices.add(new Price(start.plusDays(days - 1), close));
            }
        }
        return prices;
    }

    /** The result of an answer; an error of Kraken is thrown. */
    private static JsonNode result(String body) {
        JsonNode root = JSON.readTree(body);
        JsonNode error = root.get("error");
        if (error != null && error.isArray() && !error.isEmpty()) {
            throw new IllegalStateException("Kraken: " + error.get(0).asString());
        }
        JsonNode result = root.get("result");
        if (result == null || !result.isObject()) {
            throw new IllegalStateException("Kraken: keine Daten");
        }
        return result;
    }
}
