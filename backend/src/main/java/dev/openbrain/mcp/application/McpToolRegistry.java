package dev.openbrain.mcp.application;

import java.util.List;
import java.util.Map;

/**
 * Static tool catalog exposed by the company-brain {@code /mcp} server.
 *
 * <p>Tool names and input schemas match the {@code COMPANY_BRAIN} tool contract consumed by ACTOR and external MCP
 * clients; all tools are strictly read-only and bound to the authenticated caller's {@code AccessScope}.
 */
public final class McpToolRegistry {

    public static final String TOOL_SEARCH = "brain_search";
    public static final String TOOL_RESOLVE_WIKI_REF = "brain_resolve_wiki_ref";
    public static final String TOOL_READ_DOCUMENT = "brain_read_document";
    public static final String TOOL_LIST_PROJECTS = "brain_list_projects";
    public static final String TOOL_CONTEXT_FOR_FILES = "brain_context_for_files";
    public static final int MAX_CONTEXT_FILES = 10;

    private McpToolRegistry() {}

    public static List<Map<String, Object>> definitions() {
        return List.of(
                Map.of(
                        "name", TOOL_SEARCH,
                        "description", "Durchsucht Fachdoku, Code-Wiki und Projektwissen in company-brain",
                        "inputSchema", Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "query", Map.of("type", "string", "description", "Suchbegriff"),
                                        "limit", Map.of("type", "integer", "description", "Maximale Trefferzahl (1..50)")),
                                "required", List.of("query"))),
                Map.of(
                        "name", TOOL_RESOLVE_WIKI_REF,
                        "description", "Löst eine commit-genaue Code-Wiki-Referenz auf, z. B. gruppe/projekt/wiki/architektur.md#abschnitt@sha",
                        "inputSchema", Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "ref", Map.of("type", "string", "description", "Wiki-Referenz [projekt/]wiki/<seite>.md[#anker][@sha]"),
                                        "project", Map.of("type", "string", "description", "Optionaler Projektpfad, falls die Referenz keinen enthält"),
                                        "since", Map.of("type", "string", "description", "Optionaler Vergleichs-SHA für changedSince")),
                                "required", List.of("ref"))),
                Map.of(
                        "name", TOOL_READ_DOCUMENT,
                        "description", "Liest ein Dokument einer Wissensquelle aus company-brain",
                        "inputSchema", Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "source", Map.of("type", "integer", "description", "ID der Wissensquelle"),
                                        "path", Map.of("type", "string", "description", "Pfad des Dokuments, z. B. docs/architektur.md"),
                                        "ref", Map.of("type", "string", "description", "Optionaler Ref: live, develop oder main")),
                                "required", List.of("source", "path"))),
                Map.of(
                        "name", TOOL_LIST_PROJECTS,
                        "description", "Listet die in company-brain lesbaren Projekte auf",
                        "inputSchema", Map.of(
                                "type", "object",
                                "properties", Map.of(),
                                "required", List.of())),
                Map.of(
                        "name", TOOL_CONTEXT_FOR_FILES,
                        "description", "Sucht vor einer Änderung die Fachdoku und das Code-Wiki zu den angegebenen Dateien (höchstens 10 Pfade, je 5 Treffer)",
                        "inputSchema", Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "paths", Map.of(
                                                "type", "array",
                                                "minItems", 1,
                                                "items", Map.of("type", "string"),
                                                "maxItems", MAX_CONTEXT_FILES,
                                                "description", "Repo-relative Dateipfade, z. B. backend/src/main/Foo.java")),
                                "required", List.of("paths"))));
    }
}
