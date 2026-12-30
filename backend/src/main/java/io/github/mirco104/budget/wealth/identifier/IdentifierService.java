package io.github.mirco104.budget.wealth.identifier;

import io.github.mirco104.budget.wealth.identifier.FigiMatch.Found;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Kind;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;

/**
 * Decision 131, R108: the assets to choose for an ISIN, WKN, symbol or name. An answer is kept for a day for all users,
 * and the app asks no more than OpenFIGI allows without a key.
 */
@Service
public class IdentifierService {

    private static final Logger LOG = LoggerFactory.getLogger(IdentifierService.class);
    private static final Duration MINUTE = Duration.ofMinutes(1);
    private static final Duration KEEP = Duration.ofDays(1);
    private static final int MAX_KEPT = 500;
    // OpenFIGI without a key counts both together: a mapping is refused after 25 questions a minute, a search after 5
    private static final int MAX_MAPPING = 25;
    private static final int MAX_SEARCH = 5;

    private record Question(Kind kind, String text) {
    }

    private record Answer(List<Found> found, Instant until) {
    }

    private final ObjectProvider<OpenFigiClient> client;
    private final Clock clock;
    private final RequestLimit limit = new RequestLimit(MINUTE);
    private final Map<Question, Answer> kept = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Question, Answer> eldest) {
            return size() > MAX_KEPT;
        }
    };

    public IdentifierService(ObjectProvider<OpenFigiClient> client, Clock clock) {
        this.client = client;
        this.clock = clock;
    }

    /** Empty when nothing was asked (switched off, text too short or an ISIN not complete yet); 503 when it does not answer or the limit is reached. */
    public Optional<List<Found>> byCode(String code) {
        return search(FigiMatch.kindsOfCode(code), code);
    }

    public Optional<List<Found>> byName(String name) {
        return search(FigiMatch.kindsOfName(name), name);
    }

    private Optional<List<Found>> search(List<Kind> kinds, String text) {
        OpenFigiClient figi = client.getIfAvailable();
        if (figi == null || kinds.isEmpty()) {
            return Optional.empty();
        }
        for (Kind kind : kinds) {
            List<Found> found = ask(figi, new Question(kind, FigiMatch.normalize(text)));
            if (!found.isEmpty()) {
                return Optional.of(found);
            }
        }
        return FigiMatch.looksLikeIsin(text) && !kinds.contains(Kind.ISIN) ? Optional.empty() : Optional.of(List.of());
    }

    private List<Found> ask(OpenFigiClient figi, Question question) {
        Instant now = clock.instant();
        synchronized (kept) {
            Answer answer = kept.get(question);
            if (answer != null && now.isBefore(answer.until())) {
                return answer.found();
            }
        }
        if (!limit.take(now, question.kind() == Kind.NAME ? MAX_SEARCH : MAX_MAPPING)) {
            throw unavailable();
        }
        List<Found> found;
        try {
            found = FigiMatch.choose(question.kind(), question.text(), figi.ask(question.kind(), question.text()));
        } catch (RestClientException | JacksonException e) {
            LOG.info("OpenFIGI search failed: {}", e.getMessage());
            throw unavailable();
        }
        synchronized (kept) {
            kept.put(question, new Answer(found, now.plus(KEEP)));
        }
        return found;
    }

    private static ResponseStatusException unavailable() {
        return new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Die Suche ist gerade nicht möglich.");
    }
}
