package dev.openbrain.mcp.adapter.in;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.mcp.application.McpServerService;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * HTTP JSON-RPC 2.0 endpoint for the read-only {@code company-brain} MCP server ({@code POST /mcp}).
 *
 * <p>{@link AccessScope} is supplied exclusively by the authenticated request argument resolver.
 */
@RestController
@RequestMapping("/mcp")
class McpController {

    private final McpServerService server;

    McpController(McpServerService server) {
        this.server = server;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Map<String, @Nullable Object>> handle(
            AccessScope scope,
            @RequestBody(required = false) @Nullable Map<String, @Nullable Object> request) {
        Map<String, @Nullable Object> response = server.handle(scope, request);
        if (response == null) {
            return ResponseEntity.accepted().build();
        }
        return ResponseEntity.ok(response);
    }
}
