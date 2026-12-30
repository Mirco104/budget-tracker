package io.github.mirco104.budget.wealth.identifier;

import io.github.mirco104.budget.wealth.identifier.FigiMatch.Found;
import java.util.List;
import java.util.Optional;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** R108: the assets to choose for a typed text; 204 when the search is switched off, 503 while it is not possible. */
@RestController
public class IdentifierController {

    private final IdentifierService identifierService;

    public IdentifierController(IdentifierService identifierService) {
        this.identifierService = identifierService;
    }

    @GetMapping(path = "/api/identifiers/search", params = "code")
    public ResponseEntity<List<Found>> byCode(@RequestParam String code) {
        return answer(identifierService.byCode(code));
    }

    @GetMapping(path = "/api/identifiers/search", params = "name")
    public ResponseEntity<List<Found>> byName(@RequestParam String name) {
        return answer(identifierService.byName(name));
    }

    private static ResponseEntity<List<Found>> answer(Optional<List<Found>> found) {
        return found.map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }
}
