package io.github.mirco104.budget.wealth.identifier;

import io.github.mirco104.budget.wealth.identifier.FigiMatch.Kind;
import io.github.mirco104.budget.wealth.identifier.FigiMatch.Proposal;
import java.util.Locale;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;

/** Decision 131: the proposal for a new asset from its ISIN or WKN; empty without OpenFIGI, match or on failure. */
@Service
public class IdentifierService {

    private static final Logger LOG = LoggerFactory.getLogger(IdentifierService.class);

    private final ObjectProvider<OpenFigiClient> client;

    public IdentifierService(ObjectProvider<OpenFigiClient> client) {
        this.client = client;
    }

    public Optional<Proposal> lookup(String code) {
        Kind kind = FigiMatch.kind(code);
        OpenFigiClient figi = client.getIfAvailable();
        if (kind == null || figi == null) {
            return Optional.empty();
        }
        try {
            return FigiMatch.choose(figi.map(kind, code.trim().toUpperCase(Locale.ROOT)));
        } catch (RestClientException | JacksonException e) {
            LOG.info("OpenFIGI lookup failed: {}", e.getMessage());
            return Optional.empty();
        }
    }
}
