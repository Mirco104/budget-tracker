package io.github.mirco104.budget.wealth.identifier;

import io.github.mirco104.budget.wealth.identifier.FigiMatch.Hit;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Kind;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Decision 131, R108: securities for an ISIN, WKN, symbol or name from OpenFIGI (Bloomberg). No prices, no key,
 * identifiers free for any use; only the typed text leaves the app. On unless IDENTIFIERS_OPENFIGI_ENABLED=false.
 */
@Component
@ConditionalOnProperty(name = "app.identifiers.openfigi.enabled", havingValue = "true", matchIfMissing = true)
public class OpenFigiClient {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient client;

    public OpenFigiClient() {
        this("https://api.openfigi.com/v3", Duration.ofSeconds(5));
    }

    OpenFigiClient(String baseUrl, Duration timeout) {
        JdkClientHttpRequestFactory requests =
                new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(timeout).build());
        requests.setReadTimeout(timeout);
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(requests).build();
    }

    /** The listings for one text; throws a RestClientException when OpenFIGI fails, limits (429) or does not answer. */
    public List<Hit> ask(Kind kind, String text) {
        return kind == Kind.NAME
                // One listing per security, else a page is full of the exchanges of a single one; GR is all of Germany
                ? parse(post("/search", Map.of("query", text, "exchCode", "GR", "marketSecDes", "Equity")))
                : parseFirst(post("/mapping", List.of(switch (kind) {
                    case ISIN -> Map.of("idType", "ID_ISIN", "idValue", text);
                    case WKN -> Map.of("idType", "ID_WERTPAPIER", "idValue", text);
                    default -> Map.of("idType", "TICKER", "idValue", text, "marketSecDes", "Equity");
                })));
    }

    private String post(String path, Object body) {
        String answer = client.post().uri(path).contentType(MediaType.APPLICATION_JSON).body(body)
                .retrieve().body(String.class);
        return answer == null ? "{}" : answer;
    }

    /** The first job of a mapping; a job with "warning" or "error" (no match) has no hits. */
    static List<Hit> parseFirst(String body) {
        JsonNode jobs = JSON.readTree(body);
        return jobs.isArray() && !jobs.isEmpty() ? hits(jobs.get(0)) : List.of();
    }

    /** The first page of a search. */
    static List<Hit> parse(String body) {
        return hits(JSON.readTree(body));
    }

    private static List<Hit> hits(JsonNode answer) {
        List<Hit> hits = new ArrayList<>();
        JsonNode data = answer.get("data");
        if (data != null && data.isArray()) {
            for (JsonNode h : data) {
                hits.add(new Hit(text(h, "name"), text(h, "ticker"), text(h, "securityType"),
                        text(h, "securityType2"), text(h, "marketSector")));
            }
        }
        return hits;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }
}
