package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.application.PersonalMcpTokens;
import dev.openbrain.identity.application.port.PersonalMcpTokenRepository.Metadata;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/account/mcp-access-tokens")
class PersonalMcpTokenController {
    record CreateRequest(@NotBlank @Size(max = 100) String name) {}
    private final PersonalMcpTokens tokens;

    PersonalMcpTokenController(PersonalMcpTokens tokens) { this.tokens = tokens; }

    @GetMapping
    List<Metadata> list(CurrentUser user) {
        return tokens.list(user.id());
    }

    @PostMapping
    ResponseEntity<PersonalMcpTokens.Issued> create(CurrentUser user, @Valid @RequestBody CreateRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(tokens.issue(user.id(), request.name()));
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> revoke(CurrentUser user, @PathVariable long id) {
        if (!tokens.revoke(user.id(), id)) throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        return ResponseEntity.noContent().build();
    }
}
