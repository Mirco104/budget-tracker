package io.github.mirco104.budget.wealth.identifier;

import io.github.mirco104.budget.wealth.identifier.FigiMatch.Proposal;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Decision 129: name, class and ticker for an ISIN or WKN; 204 without a proposal. */
@RestController
public class IdentifierController {

    private final IdentifierService identifierService;

    public IdentifierController(IdentifierService identifierService) {
        this.identifierService = identifierService;
    }

    @GetMapping("/api/identifiers/lookup")
    public ResponseEntity<Proposal> lookup(@RequestParam String code) {
        return identifierService.lookup(code).map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }
}
