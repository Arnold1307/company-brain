# Plan 4: MCP-Brücke (Server und Verbindungen) – Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Open Brain bietet einen MCP-Server für company-mcp, contextchat und Coding-Agenten an und kann als MCP-Client Doku an company-wiki (oder jeden anderen MCP-Server) übergeben – bleibt aber ohne diese Verbindungen voll nutzbar.

**Architecture:** Neues Modul `mcp`. Server über `spring-ai-starter-mcp-server-webmvc` (Streamable HTTP unter `/mcp`), Werkzeuge als dünne Adapter auf bestehende Use Cases; Authentifizierung per Bearer-PAT → `AccessScope` wie im Web. Clients: Tabelle `mcp_connection` (Token verschlüsselt), `McpClientFactory` baut pro Aufruf einen `McpSyncClient`; `WikiDocTarget` implementiert `DocTarget` aus Plan 3 über ein konfiguriertes Werkzeug.

**Tech Stack:** Spring AI MCP (Version aus `spring-ai-bom` 2.0.2), MCP Java SDK, Spring Security.

**Spec:** `docs/superpowers/specs/2026-11-15-einfacher-start-und-doku-bruecke-design.md` (§7)

**Voraussetzung:** Plan 1. Für `generate_docs` und `WikiDocTarget`: Plan 3.

## Global Constraints

- **Vor Task 1 klären:** Endpunkt, Transport und Werkzeugnamen von company-mcp und company-wiki (nicht in diesem Workspace). Ergebnis als Abschnitt „Gegenstellen“ in die Spec §7 schreiben. Bietet company-wiki kein MCP, entfällt Task 4 zugunsten eines REST-`DocTarget` mit gleicher Schnittstelle.
- MCP-Server nur mit `Authorization: Bearer <GitLab-PAT>`; ohne/ungültig → 401. Kein Session-Cookie, kein CSRF auf `/mcp`.
- PAT wird wie im Web geprüft (`PatGateway.account`), Konto über GitLab-Benutzername zugeordnet; existiert kein Konto, gilt der PAT trotzdem für Lesen (Scope nur aus GitLab-Rechten), aber `generate_docs` verlangt ein Konto.
- Werkzeugausgaben enthalten nie gefilterte Treffer oder Hinweise darauf (Spec §4 Sichtbarkeit).
- Ratenbegrenzung `/mcp`: 60 Aufrufe/min je PAT-Hash.
- Ausgehende MCP-Aufrufe: Timeout 30 s, keine Weitergabe des Nutzer-PAT, nur des Verbindungs-Tokens.

## Review Focus

- PAT ohne Rechte am Vault ruft `search_knowledge` → leere Liste, kein Fehlertext, der das Vault nennt (Task 2).
- Abgelaufener PAT → 401 mit `GITLAB_PAT_EXPIRED`, nicht 500 (Task 1).
- MCP-Verbindung nicht erreichbar → Verbindungen-Seite zeigt „nicht erreichbar“, Publish liefert 502 `MCP_UNAVAILABLE`, Lauf bleibt `DONE` (Task 4).
- Werkzeug-Zuordnung verweist auf Feld, das das Zielwerkzeug nicht hat → Speichern verweigert mit Feldname (Task 3).
- `generate_docs` für Projekt ohne `codePaths` → Werkzeugfehler mit `DOCGEN_CODE_DISABLED` als lesbarer Text (Task 2).

---

## Dateistruktur

```
backend/src/main/java/dev/openbrain/mcp/
  package-info.java
  server/McpServerConfig.java           Werkzeug-Registrierung
  server/McpBearerAuthFilter.java       PAT → McpPrincipal, AccessScope
  server/KnowledgeTools.java            search_knowledge, read_document
  server/FindingTools.java              list_findings, get_finding, list_changes
  server/DocTools.java                  generate_docs, get_doc_run
  client/McpConnection.java, McpConnectionStore.java, JdbcMcpConnectionStore.java
  client/McpClientFactory.java
  client/WikiDocTarget.java             implements docgen DocTarget
  adapter/in/McpConnectionController.java  /api/admin/mcp-connections
backend/src/main/resources/db/migration/V21__mcp_connection.sql
frontend/src/features/connections/ConnectionsPage.tsx, *.test.tsx
```

---

### Task 1: MCP-Server mit PAT-Anmeldung

**Files:**
- Modify: `backend/pom.xml` (+ `org.springframework.ai:spring-ai-starter-mcp-server-webmvc`), `application.yaml` (`spring.ai.mcp.server.name: open-brain`, `protocol: STREAMABLE`, Endpunkt `/mcp`), `platform/web/SecurityConfig.java` (zweite `SecurityFilterChain` mit `@Order(1)` für `/mcp/**`: stateless, CSRF aus, `McpBearerAuthFilter`)
- Create: `mcp/package-info.java`, `mcp/server/McpServerConfig.java`, `mcp/server/McpBearerAuthFilter.java`
- Test: `mcp/McpAuthIT.java` (GitLab per JDK-`HttpServer` gefälscht, wie `ConnectGitLabIT`)

**Interfaces:**
- Consumes: `PatGateway.account/tokenInfo`, `AccessScopeResolver` (neue Methode `resolveForPat(String pat) -> AccessScope`, gleiche 5-min-Cache-Logik, Schlüssel = sha256(PAT)).
- Produces: `record McpPrincipal(@Nullable UserId user, String gitlabUsername, AccessScope scope)` als `Authentication`-Principal; Werkzeuge holen ihn über `SecurityContextHolder`.
- ArchUnit `accessScopeOnlyFromResolver` bleibt gültig (Filter ruft Resolver).

- [ ] **Step 1:** Tests: ohne Header → 401; ungültiger PAT → 401 `GITLAB_PAT_INVALID`; abgelaufen → 401 `GITLAB_PAT_EXPIRED`; gültig → MCP `initialize` liefert `serverInfo.name == "open-brain"`; 61. Aufruf in einer Minute → 429.
- [ ] **Step 2–4:** FAIL → umsetzen → PASS.
- [ ] **Step 5:** Commit `feat(mcp): mcp server endpoint with gitlab pat auth`.

---

### Task 2: Werkzeuge

**Files:**
- Create: `mcp/server/KnowledgeTools.java`, `FindingTools.java`, `DocTools.java`
- Test: `mcp/McpToolsIT.java` (echter MCP-Client aus dem SDK gegen den laufenden Testserver)

**Interfaces:**
- Consumes: `SearchKnowledge`, Dokument lesen (Use Case hinter `GET /api/documents`), Befunde-Listing und -Detail, Änderungen-Listing, `StartDocRun`, `DocRunStore` – jeweils mit `McpPrincipal.scope()`.
- Produces (Werkzeugname → Eingabe → Ausgabe, JSON):
  - `search_knowledge {query, limit≤20}` → `[{source, path, heading, excerpt, ref, commit}]`
  - `read_document {source, path, ref?}` → `{title, frontmatter, markdown, commit}`
  - `list_findings {status?, source?, limit≤50}` → `[{id, kind, status, project, vaultPath, summary}]`
  - `get_finding {id}` → Befund mit beiden Zitaten
  - `list_changes {source?, since?, limit≤50}` → `[{source, kind, title, commit, date, liveStage}]`
  - `generate_docs {source, template: SPEC|TECH_DOCS|CHANGE_EXPLAINER}` → `{runId, status}`; ohne Konto → Werkzeugfehler „Für Doku-Läufe ist ein Open-Brain-Konto nötig“.
  - `get_doc_run {id, includeDiff?}` → Lauf, Dateiliste, optional `DocDiff`
- Beschreibungstexte der Werkzeuge deutsch und englisch in einem Satz, damit Agenten sie verstehen.

- [ ] **Step 1:** Tests: `tools/list` enthält genau die 7 Namen; `search_knowledge` mit PAT ohne Vault-Recht → nur Projekt-Treffer; `read_document` auf fremde Quelle → Werkzeugfehler „nicht gefunden“; `generate_docs` ohne `codePaths` → Fehlertext enthält `DOCGEN_CODE_DISABLED`.
- [ ] **Step 2–4:** FAIL → umsetzen → PASS.
- [ ] **Step 5:** README-Abschnitt „MCP“: Beispiel-Konfiguration für einen Client (`{"url": "https://<host>/mcp", "headers": {"Authorization": "Bearer <PAT>"}}`).
- [ ] **Step 6:** Commit `feat(mcp): read and docgen tools`.

---

### Task 3: MCP-Verbindungen verwalten

**Files:**
- Create: `V21__mcp_connection.sql`, `mcp/client/McpConnection.java`, `McpConnectionStore.java`, `JdbcMcpConnectionStore.java`, `McpClientFactory.java`, `mcp/adapter/in/McpConnectionController.java`
- Create: `frontend/src/features/connections/ConnectionsPage.tsx`, Test; Route `/verbindungen` (nur Admin), Navigation unter „Einstellungen“
- Test: `mcp/McpConnectionIT.java` (Fake-MCP-Server aus dem SDK im Test gestartet)

**Interfaces:**
- Produces:
  - Tabelle `mcp_connection(id, name unique, url, token_encrypted null, doc_tool null, arg_mapping jsonb, created_at, updated_at)`
  - `record McpConnection(long id, String name, URI url, boolean hasToken, @Nullable String docTool, Map<String,String> argMapping)`; `argMapping` ordnet Werkzeug-Argumente Platzhaltern zu: `{{title}}`, `{{path}}`, `{{content}}`, `{{folder}}`, `{{source}}`, `{{commit}}`.
  - `McpClientFactory.tools(McpConnection) -> List<ToolInfo>` mit `record ToolInfo(String name, String description, Set<String> requiredArgs, Set<String> allArgs)`; `call(McpConnection, String tool, Map<String,Object> args) -> String`.
  - `GET/POST/PUT/DELETE /api/admin/mcp-connections`, `POST /api/admin/mcp-connections/{id}/test` → `{reachable, tools: [...]}`; Token nur schreibbar, Antwort `hasToken`.
  - Speichern prüft: jedes `requiredArgs` des `docTool` ist in `argMapping`, jeder Schlüssel in `argMapping` ∈ `allArgs`; sonst 422 `MCP_MAPPING_INVALID` mit Feldname.

- [ ] **Step 1:** Tests: Verbindung zu Fake-Server → `test` listet dessen Werkzeuge; Token taucht in keiner Antwort und keinem Log auf; Zuordnung mit unbekanntem Feld → 422 mit Feldnamen; Server aus → `reachable: false`.
- [ ] **Step 2–4:** FAIL → umsetzen → PASS; Frontend-Test: Formular zeigt nach „Testen“ Werkzeugauswahl und je Pflichtfeld ein Platzhalter-Dropdown.
- [ ] **Step 5:** Commit `feat(mcp): manage outgoing mcp connections`.

---

### Task 4: Doku an company-wiki übergeben

**Files:**
- Create: `mcp/client/WikiDocTarget.java`
- Modify: `docgen/application/PublishDocRun.java` (Ziel `WIKI` mit `connection`-ID), `frontend/src/features/docgen/DocRunView.tsx` (Ziel-Auswahl listet Verbindungen mit `docTool`)
- Test: `mcp/WikiDocTargetIT.java`

**Interfaces:**
- Consumes: `DocTarget`, `PublishOutcome.External(List<String> urlsOrIds)` aus Plan 3 Task 5; `McpClientFactory.call`.
- Produces: je Datei ein `call(connection, docTool, args)` mit aufgelösten Platzhaltern (`title` = erste Überschrift oder Dateiname); Rückgabetext wird als Link/ID gespeichert, wenn er wie eine URL aussieht. Teilerfolg: bereits übertragene Dateien bleiben, Ergebnis listet Fehler je Datei.

- [ ] **Step 1:** Tests: Fake-Wiki-Werkzeug zählt Aufrufe → 3 Dateien = 3 Aufrufe mit korrektem `content`; Fake wirft bei Datei 2 → Ergebnis enthält 2 Erfolge + 1 Fehler, HTTP 207; Server aus → 502 `MCP_UNAVAILABLE`.
- [ ] **Step 2–4:** FAIL → umsetzen → PASS.
- [ ] **Step 5:** Manuell gegen echtes company-wiki (nach Klärung aus Global Constraints): Lauf → „An company-wiki übergeben“ → Seite im Wiki vorhanden.
- [ ] **Step 6:** Spec-Status in README „Offen“: Punkt „MCP-Anbindung an contextchat Ende-zu-Ende belegen“ mit Ergebnis aktualisieren.
- [ ] **Step 7:** Commit `feat(mcp): publish generated docs to wiki via mcp`.
