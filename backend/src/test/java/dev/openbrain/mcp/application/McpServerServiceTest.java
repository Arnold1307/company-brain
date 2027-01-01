package dev.openbrain.mcp.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.application.GetGoLiveView;
import dev.openbrain.changes.application.ProjectView;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.Freshness;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.knowledge.application.SearchHit;
import dev.openbrain.knowledge.application.SearchKnowledge;
import dev.openbrain.knowledge.application.SearchQuery;
import dev.openbrain.wiki.application.WikiService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class McpServerServiceTest {

    private SearchKnowledge searchKnowledge;
    private ReadDocument readDocument;
    private WikiService wikiService;
    private GetGoLiveView goLiveView;
    private McpServerService service;
    private AccessScope scope;

    @BeforeEach
    void setUp() {
        searchKnowledge = mock(SearchKnowledge.class);
        readDocument = mock(ReadDocument.class);
        wikiService = mock(WikiService.class);
        goLiveView = mock(GetGoLiveView.class);
        service = new McpServerService(searchKnowledge, readDocument, wikiService, goLiveView, JsonMapper.builder().build());
        scope = mock(AccessScope.class);
    }

    private Map<String, @Nullable Object> call(@Nullable Map<String, @Nullable Object> request) {
        return Objects.requireNonNull(service.handle(scope, request));
    }

    private static String fieldText(Map<String, @Nullable Object> resp, String key) {
        return String.valueOf(Objects.requireNonNull(resp.get(key)));
    }

    @Test
    void initializePingNotificationsAndToolsList() {
        var init = call(Map.of("jsonrpc", "2.0", "id", 1, "method", "initialize"));
        assertThat(init.get("id")).isEqualTo(1);
        assertThat(fieldText(init, "result")).contains(McpServerService.PROTOCOL_VERSION, "company-brain");

        var ping = call(Map.of("jsonrpc", "2.0", "id", 2, "method", "ping"));
        assertThat(ping).containsEntry("result", Map.of());

        assertThat(service.handle(scope, Map.of("jsonrpc", "2.0", "method", "notifications/initialized"))).isNull();

        var tools = call(Map.of("jsonrpc", "2.0", "id", 3, "method", "tools/list"));
        assertThat(fieldText(tools, "result")).contains(
                McpToolRegistry.TOOL_SEARCH,
                McpToolRegistry.TOOL_RESOLVE_WIKI_REF,
                McpToolRegistry.TOOL_READ_DOCUMENT,
                McpToolRegistry.TOOL_LIST_PROJECTS,
                McpToolRegistry.TOOL_CONTEXT_FOR_FILES);
    }

    @Test
    void contextForFilesPrefersFullPathThenFallsBackToFileNameAndCapsInput() {
        var fullPathHit = new SearchHit(
                new SourceId(42L), "wiki/arch.md", "intro", RefKind.LIVE,
                new CommitSha("0123456789abcdef0123456789abcdef01234567"),
                new Freshness(0, Instant.parse("2026-11-26T10:00:00Z")),
                "Full-path context", 0.9, false);
        var nameHit = new SearchHit(
                new SourceId(42L), "wiki/arch.md", "intro", RefKind.LIVE,
                new CommitSha("0123456789abcdef0123456789abcdef01234567"),
                new Freshness(0, Instant.parse("2026-11-26T10:00:00Z")),
                "File-name fallback", 0.9, false);
        when(searchKnowledge.search(eq(scope), argThat(q -> q.text().equals("backend/src/Foo.java"))))
                .thenReturn(List.of(fullPathHit));
        when(searchKnowledge.search(eq(scope), argThat(q -> q.text().equals("backend/src/Bar.java")))).thenReturn(List.of());
        when(searchKnowledge.search(eq(scope), argThat(q -> q.text().equals("Bar.java")))).thenReturn(List.of());
        when(searchKnowledge.search(eq(scope), argThat(q -> q.text().equals("other/src/Baz.java")))).thenReturn(List.of());
        when(searchKnowledge.search(eq(scope), argThat(q -> q.text().equals("Baz.java")))).thenReturn(List.of(nameHit));

        var resp = call(Map.of(
                "jsonrpc", "2.0", "id", 30, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_CONTEXT_FOR_FILES,
                        "arguments", Map.of("paths", List.of("backend/src/Foo.java", "backend/src/Bar.java",
                                "other/src/Baz.java")))));
        assertThat(fieldText(resp, "result")).contains("Full-path context", "File-name fallback", "backend/src/Foo.java",
                "other/src/Baz.java", "isError=false");

        var empty = call(Map.of(
                "jsonrpc", "2.0", "id", 31, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_CONTEXT_FOR_FILES, "arguments", Map.of("paths", List.of()))));
        assertThat(fieldText(empty, "error")).contains("-32602");

        var tooMany = call(Map.of(
                "jsonrpc", "2.0", "id", 32, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_CONTEXT_FOR_FILES, "arguments", Map.of("paths",
                        java.util.stream.IntStream.range(0, 11).mapToObj(i -> "f" + i + ".java").toList()))));
        assertThat(fieldText(tooMany, "error")).contains("-32602");

        var invalid = call(Map.of(
                "jsonrpc", "2.0", "id", 33, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_CONTEXT_FOR_FILES, "arguments",
                        Map.of("paths", List.of("backend/src/Foo.java", "../private.txt")))));
        assertThat(fieldText(invalid, "error")).contains("-32602");
    }

    @Test
    void brainSearchDelegatesWithinCallerAccessScope() {
        var hit = new SearchHit(
                new SourceId(42L), "wiki/arch.md", "intro", RefKind.LIVE,
                new CommitSha("0123456789abcdef0123456789abcdef01234567"),
                new Freshness(0, Instant.parse("2026-11-26T10:00:00Z")),
                "Retry policy", 0.9, false);
        when(searchKnowledge.search(eq(scope), any(SearchQuery.class))).thenReturn(List.of(hit));

        var resp = call(Map.of(
                "jsonrpc", "2.0", "id", "s1", "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_SEARCH, "arguments", Map.of("query", "retry", "limit", 5))));

        assertThat(fieldText(resp, "result")).contains("Retry policy", "isError=false");
    }

    @Test
    void brainResolveWikiRefHandlesSuccessAndInvalidRef() {
        var resolved = new WikiService.ResolvedWikiRef(
                "grp/app/wiki/arch.md", 42L, "grp/app", "wiki/arch.md", null, "abc1234", "abc1234", "# Arch", false);
        when(wikiService.resolveGlobal(scope, "grp/app/wiki/arch.md", null, null)).thenReturn(resolved);

        var okResp = call(Map.of(
                "jsonrpc", "2.0", "id", 10, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_RESOLVE_WIKI_REF, "arguments", Map.of("ref", "grp/app/wiki/arch.md"))));
        assertThat(fieldText(okResp, "result")).contains("# Arch", "isError=false");

        when(wikiService.resolveGlobal(scope, "bad/ref", null, null))
                .thenThrow(new IllegalArgumentException("Page not found"));
        var errResp = call(Map.of(
                "jsonrpc", "2.0", "id", 11, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_RESOLVE_WIKI_REF, "arguments", Map.of("ref", "bad/ref"))));
        assertThat(fieldText(errResp, "result")).contains("Page not found", "isError=true");

        when(wikiService.resolveGlobal(scope, "db/down", null, null))
                .thenThrow(new IllegalStateException("select secret from doc"));
        assertThatThrownBy(() -> call(Map.of(
                "jsonrpc", "2.0", "id", 12, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_RESOLVE_WIKI_REF, "arguments", Map.of("ref", "db/down")))))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void brainReadDocumentAndListProjectsWorkAndMaskMissingDocuments() {
        var doc = new DocumentView(
                new SourceId(42L), "docs/guide.md", RefKind.MAIN, DocumentType.DOC, "Guide",
                Map.of(), List.of("arch"), List.of(), List.of(),
                "abc1234", "abc1234", "author", new Freshness(0, Instant.parse("2026-11-26T10:00:00Z")));
        when(readDocument.read(scope, new SourceId(42L), "docs/guide.md", RefKind.MAIN)).thenReturn(doc);

        var okResp = call(Map.of(
                "jsonrpc", "2.0", "id", 20, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_READ_DOCUMENT,
                        "arguments", Map.of("source", "42", "path", "docs/guide.md", "ref", "main"))));
        assertThat(fieldText(okResp, "result")).contains("Guide", "isError=false");

        when(readDocument.read(scope, new SourceId(99L), "secret.md", null)).thenThrow(new DocumentNotFound());
        var notFoundResp = call(Map.of(
                "jsonrpc", "2.0", "id", 21, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_READ_DOCUMENT,
                        "arguments", Map.of("source", 99, "path", "secret.md"))));
        assertThat(fieldText(notFoundResp, "result")).contains("No such document.", "isError=true");

        when(goLiveView.projects(scope)).thenReturn(List.of(new ProjectView(new SourceId(42L), "Demo", "grp/demo")));
        var projectsResp = call(Map.of(
                "jsonrpc", "2.0", "id", 22, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_LIST_PROJECTS)));
        assertThat(fieldText(projectsResp, "result")).contains("grp/demo", "isError=false");
    }

    @Test
    void rejectsMalformedRequestsUnknownMethodsAndInvalidParams() {
        assertThat(fieldText(call(null), "error")).contains("-32600");
        assertThat(fieldText(call(Map.of("jsonrpc", "2.0", "id", 1)), "error")).contains("-32600");
        assertThat(fieldText(call(Map.of("jsonrpc", "2.0", "id", 2, "method", "nope")), "error")).contains("-32601");
        assertThat(fieldText(call(Map.of("jsonrpc", "2.0", "id", 3, "method", "tools/call")), "error")).contains("-32602");
        assertThat(fieldText(call(Map.of(
                "jsonrpc", "2.0", "id", 4, "method", "tools/call",
                "params", Map.of("name", "unknown_tool"))), "error")).contains("-32602");
        assertThat(fieldText(call(Map.of(
                "jsonrpc", "2.0", "id", 5, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_SEARCH, "arguments", Map.of()))), "error")).contains("-32602");
        assertThat(fieldText(call(Map.of(
                "jsonrpc", "2.0", "id", 6, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_RESOLVE_WIKI_REF, "arguments", Map.of()))), "error")).contains("-32602");
        assertThat(fieldText(call(Map.of(
                "jsonrpc", "2.0", "id", 7, "method", "tools/call",
                "params", Map.of("name", McpToolRegistry.TOOL_READ_DOCUMENT,
                        "arguments", Map.of("source", 42, "path", "a.md", "ref", "invalid")))), "error")).contains("-32602");
    }
}
