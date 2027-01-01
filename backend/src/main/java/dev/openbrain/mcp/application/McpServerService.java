package dev.openbrain.mcp.application;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.application.GetGoLiveView;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.knowledge.application.SearchHit;
import dev.openbrain.knowledge.application.SearchKnowledge;
import dev.openbrain.knowledge.application.SearchQuery;
import dev.openbrain.wiki.application.WikiService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Read-only Model Context Protocol (JSON-RPC 2.0) server for {@code company-brain}.
 *
 * <p>Every tool call executes strictly inside the caller's {@link AccessScope}. Missing and unauthorized resources
 * return identical tool error text so unreadable sources are never disclosed.
 */
@Service
public class McpServerService {

    public static final String PROTOCOL_VERSION = "2025-03-26";
    public static final int ERR_INVALID_REQUEST = -32600;
    public static final int ERR_METHOD_NOT_FOUND = -32601;
    public static final int ERR_INVALID_PARAMS = -32602;

    private final SearchKnowledge searchKnowledge;
    private final ReadDocument readDocument;
    private final WikiService wikiService;
    private final GetGoLiveView goLiveView;
    private final JsonMapper json;

    public McpServerService(
            SearchKnowledge searchKnowledge,
            ReadDocument readDocument,
            WikiService wikiService,
            GetGoLiveView goLiveView,
            JsonMapper json) {
        this.searchKnowledge = searchKnowledge;
        this.readDocument = readDocument;
        this.wikiService = wikiService;
        this.goLiveView = goLiveView;
        this.json = json;
    }

    /**
     * Handles one JSON-RPC 2.0 MCP request. Returns {@code null} for notifications that expect no response body.
     */
    public @Nullable Map<String, @Nullable Object> handle(
            AccessScope scope, @Nullable Map<String, @Nullable Object> request) {
        if (request == null || !"2.0".equals(request.get("jsonrpc"))) {
            return error(request == null ? null : request.get("id"), ERR_INVALID_REQUEST, "Invalid JSON-RPC 2.0 request");
        }
        Object id = request.get("id");
        Object rawMethod = request.get("method");
        if (!(rawMethod instanceof String method) || method.isBlank()) {
            return error(id, ERR_INVALID_REQUEST, "Missing method");
        }
        if (method.startsWith("notifications/")) {
            return null;
        }
        return switch (method) {
            case "initialize" -> ok(id, Map.of(
                    "protocolVersion", PROTOCOL_VERSION,
                    "capabilities", Map.of("tools", Map.of("listChanged", false)),
                    "serverInfo", Map.of("name", "company-brain", "version", "1.0.0")));
            case "ping" -> ok(id, Map.of());
            case "tools/list" -> ok(id, Map.of("tools", McpToolRegistry.definitions()));
            case "tools/call" -> callTool(scope, id, asMap(request.get("params")));
            default -> error(id, ERR_METHOD_NOT_FOUND, "Unknown method: " + method);
        };
    }

    private Map<String, @Nullable Object> callTool(
            AccessScope scope, @Nullable Object id, @Nullable Map<String, @Nullable Object> params) {
        if (params == null) {
            return error(id, ERR_INVALID_PARAMS, "Missing params");
        }
        String name = stringParam(params, "name");
        if (name == null || name.isBlank()) {
            return error(id, ERR_INVALID_PARAMS, "Missing tool name");
        }
        Map<String, @Nullable Object> args = asMap(params.get("arguments"));
        Map<String, @Nullable Object> safeArgs = args != null ? args : Map.of();

        return switch (name) {
            case McpToolRegistry.TOOL_SEARCH -> invokeSearch(scope, id, safeArgs);
            case McpToolRegistry.TOOL_RESOLVE_WIKI_REF -> invokeResolveWikiRef(scope, id, safeArgs);
            case McpToolRegistry.TOOL_READ_DOCUMENT -> invokeReadDocument(scope, id, safeArgs);
            case McpToolRegistry.TOOL_LIST_PROJECTS -> ok(id, toolOk(goLiveView.projects(scope)));
            case McpToolRegistry.TOOL_CONTEXT_FOR_FILES -> invokeContextForFiles(scope, id, safeArgs);
            default -> error(id, ERR_INVALID_PARAMS, "Unknown tool: " + name);
        };
    }

    private Map<String, @Nullable Object> invokeSearch(
            AccessScope scope, @Nullable Object id, Map<String, @Nullable Object> args) {
        String query = stringParam(args, "query");
        if (query == null || query.isBlank()) {
            return error(id, ERR_INVALID_PARAMS, "Argument 'query' is required");
        }
        int limit = 20;
        Object rawLimit = args.get("limit");
        if (rawLimit instanceof Number number) {
            limit = Math.max(1, Math.min(50, number.intValue()));
        }
        var hits = searchKnowledge.search(scope, new SearchQuery(query, Set.of(), List.of(), Set.of(), limit, 0));
        return ok(id, toolOk(hits));
    }

    /**
     * For each file path, returns the knowledge hits that mention the file (full path first, then its name).
     * Searches run inside the caller's scope, so the result never reveals unreadable sources.
     */
    private Map<String, @Nullable Object> invokeContextForFiles(
            AccessScope scope, @Nullable Object id, Map<String, @Nullable Object> args) {
        List<String> paths = stringListParam(args, "paths");
        if (paths == null || paths.isEmpty()) {
            return error(id, ERR_INVALID_PARAMS, "Argument 'paths' must list at least one file path");
        }
        if (paths.size() > McpToolRegistry.MAX_CONTEXT_FILES) {
            return error(id, ERR_INVALID_PARAMS, "Argument 'paths' accepts at most " + McpToolRegistry.MAX_CONTEXT_FILES + " paths");
        }
        Map<String, List<SearchHit>> context = new LinkedHashMap<>();
        for (String path : paths) {
            String name = path.substring(path.lastIndexOf('/') + 1);
            var hits = searchKnowledge.search(scope, new SearchQuery(path, Set.of(), List.of(), Set.of(), 5, 0));
            if (hits.isEmpty() && !name.equals(path)) {
                hits = searchKnowledge.search(scope, new SearchQuery(name, Set.of(), List.of(), Set.of(), 5, 0));
            }
            context.put(path, hits);
        }
        return ok(id, toolOk(context));
    }

    private Map<String, @Nullable Object> invokeResolveWikiRef(
            AccessScope scope, @Nullable Object id, Map<String, @Nullable Object> args) {
        String ref = stringParam(args, "ref");
        if (ref == null || ref.isBlank()) {
            return error(id, ERR_INVALID_PARAMS, "Argument 'ref' is required");
        }
        try {
            var resolved = wikiService.resolveGlobal(scope, ref, stringParam(args, "project"), stringParam(args, "since"));
            return ok(id, toolOk(resolved));
        } catch (IllegalArgumentException err) {
            // Only rejected references are explained; anything else becomes a generic 500 without internals.
            return ok(id, toolError(err.getMessage() == null ? "Invalid wiki reference." : err.getMessage()));
        }
    }

    private Map<String, @Nullable Object> invokeReadDocument(
            AccessScope scope, @Nullable Object id, Map<String, @Nullable Object> args) {
        Long source = longParam(args, "source");
        String path = stringParam(args, "path");
        if (source == null || path == null || path.isBlank()) {
            return error(id, ERR_INVALID_PARAMS, "Arguments 'source' (integer) and 'path' are required");
        }
        RefKind refKind;
        try {
            refKind = parseRef(stringParam(args, "ref"));
        } catch (IllegalArgumentException badRef) {
            return error(id, ERR_INVALID_PARAMS, badRef.getMessage() == null ? "Invalid ref" : badRef.getMessage());
        }
        try {
            var doc = readDocument.read(scope, new SourceId(source), path, refKind);
            return ok(id, toolOk(doc));
        } catch (DocumentNotFound notFound) {
            return ok(id, toolError("No such document."));
        }
    }

    private Map<String, Object> toolOk(Object payload) {
        return Map.of(
                "content", List.of(Map.of("type", "text", "text", json.writeValueAsString(payload))),
                "isError", false);
    }

    private static Map<String, Object> toolError(String message) {
        return Map.of(
                "content", List.of(Map.of("type", "text", "text", message)),
                "isError", true);
    }

    private static Map<String, @Nullable Object> ok(@Nullable Object id, Object result) {
        Map<String, @Nullable Object> resp = new LinkedHashMap<>();
        resp.put("jsonrpc", "2.0");
        resp.put("id", id);
        resp.put("result", result);
        return resp;
    }

    private static Map<String, @Nullable Object> error(@Nullable Object id, int code, String message) {
        Map<String, @Nullable Object> resp = new LinkedHashMap<>();
        resp.put("jsonrpc", "2.0");
        resp.put("id", id);
        resp.put("error", Map.of("code", code, "message", message));
        return resp;
    }

    @SuppressWarnings("unchecked")
    private static @Nullable Map<String, @Nullable Object> asMap(@Nullable Object raw) {
        return raw instanceof Map<?, ?> map ? (Map<String, @Nullable Object>) map : null;
    }

    private static @Nullable String stringParam(Map<String, @Nullable Object> map, String key) {
        Object value = map.get(key);
        return value instanceof String s ? s : null;
    }

    private static @Nullable List<String> stringListParam(Map<String, @Nullable Object> map, String key) {
        Object value = map.get(key);
        if (!(value instanceof List<?> items)) {
            return null;
        }
        List<String> result = new java.util.ArrayList<>();
        for (Object item : items) {
            if (!(item instanceof String s) || s.isBlank()) return null;
            String path = s.strip();
            if (path.startsWith("/") || path.contains("\\")
                    || java.util.Arrays.stream(path.split("/", -1))
                            .anyMatch(segment -> segment.isBlank() || segment.equals(".") || segment.equals(".."))) {
                return null;
            }
            result.add(path);
        }
        return result;
    }

    private static @Nullable Long longParam(Map<String, @Nullable Object> map, String key) {
        Object value = map.get(key);
        if (value instanceof Number n) {
            return n.longValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Long.parseLong(s.strip());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static @Nullable RefKind parseRef(@Nullable String ref) {
        if (ref == null || ref.isBlank()) {
            return null;
        }
        return switch (ref.trim().toLowerCase(Locale.ROOT)) {
            case "live" -> RefKind.LIVE;
            case "develop" -> RefKind.DEVELOP;
            case "main" -> RefKind.MAIN;
            default -> throw new IllegalArgumentException("ref must be live, develop or main");
        };
    }
}
