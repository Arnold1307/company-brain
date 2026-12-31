package dev.openbrain.mcpclient.adapter.in;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.mcpclient.application.McpTokenService;
import dev.openbrain.mcpclient.application.port.McpTokenRepository.TokenView;
import dev.openbrain.mcpclient.domain.McpTokenRules;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST endpoints for a person's personal MCP tokens. The plaintext token is never returned by any endpoint.
 */
@RestController
@RequestMapping("/api/mcp-tokens")
class McpTokenController {
    private final McpTokenService tokens;

    McpTokenController(McpTokenService tokens) {
        this.tokens = tokens;
    }

    record TokenRequest(@Nullable String name, @Nullable String mcpUrl, @Nullable String website,
            @Nullable String authToken) {}

    record IdJson(long id) {}

    @GetMapping
    List<TokenView> list(CurrentUser user) {
        return tokens.listOwn(user.id());
    }

    @PostMapping
    ResponseEntity<?> save(@RequestBody TokenRequest request, CurrentUser user) {
        long id = tokens.save(user.id(), request.name(), request.mcpUrl(), request.website(), request.authToken());
        return ResponseEntity.status(201).body(new IdJson(id));
    }

    @GetMapping("/{id}")
    ResponseEntity<?> get(@PathVariable long id, CurrentUser user) {
        return tokens.get(id, user.id()).<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable long id, CurrentUser user) {
        return tokens.delete(id, user.id()) ? ResponseEntity.noContent().build() : ResponseEntity.notFound().build();
    }

    @ExceptionHandler(McpTokenRules.InvalidMcpToken.class)
    ResponseEntity<String> invalid(McpTokenRules.InvalidMcpToken invalid) {
        return ResponseEntity.badRequest().body(invalid.getMessage());
    }
}
