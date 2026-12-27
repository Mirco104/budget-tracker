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
 * Decision 131: name and kind of an ISIN or WKN from OpenFIGI (Bloomberg). No prices, no key, identifiers
 * free for any use; only the code leaves the app. On unless IDENTIFIERS_OPENFIGI_ENABLED=false.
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

    /** The hits of one code; throws a RestClientException when OpenFIGI fails, limits (429) or does not answer. */
    public List<Hit> map(Kind kind, String code) {
        String idType = kind == Kind.ISIN ? "ID_ISIN" : "ID_WERTPAPIER";
        String body = client.post().uri("/mapping").contentType(MediaType.APPLICATION_JSON)
                .body(List.of(Map.of("idType", idType, "idValue", code)))
                .retrieve().body(String.class);
        return body == null ? List.of() : parse(body);
    }

    /** The hits of the first job; a job with "warning" or "error" (no match) has none. */
    static List<Hit> parse(String body) {
        List<Hit> hits = new ArrayList<>();
        JsonNode jobs = JSON.readTree(body);
        if (!jobs.isArray() || jobs.isEmpty()) {
            return hits;
        }
        JsonNode data = jobs.get(0).get("data");
        if (data == null || !data.isArray()) {
            return hits;
        }
        for (JsonNode h : data) {
            hits.add(new Hit(text(h, "name"), text(h, "securityType"), text(h, "securityType2"),
                    text(h, "marketSector")));
        }
        return hits;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asString();
    }
}
