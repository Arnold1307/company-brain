# Plan 5: Konsolidierung von openwiki und contextchat in company-brain

> **For agentic workers:** Umsetzung task-weise mit superpowers:executing-plans oder superpowers:subagent-driven-development. Schritte mit `- [ ]` abhaken.

**Goal:** `company-brain` (Open Brain) wird die einzige Wissens-Plattform. Die Funktionen von `openwiki` (Code-Wiki, Schnittstellen, Doku-Erzeugung) und `contextchat` (Wissens-Chat, Kontext-Zirkel, Ad-hoc-Uploads, Agenten, MCP-Client) laufen im bestehenden Modulith mit einer PostgreSQL-Datenbank und dem `AccessScope`-Berechtigungsmodell. `openwiki` und `contextchat` werden danach auf GitHub schreibgeschützt archiviert.

**Entscheidungsgrundlage:** `sdlc-plattform/adr/ADR-003-wissen.md` (angenommen 16.11.2026, Entscheidung E3) und `sdlc-plattform/specs/08-portfolio-bereinigung.md` (A-5). Dieser Plan füllt die Lücke zwischen diesen Entscheidungen und den Plänen 1 bis 4, die nur Open-Brain-Themen abdecken.

**Ausgangslage (Stand 16.11.2026):**
- `openwiki`: lokaler Klon unter `C:\development\SDLC\openwiki` (aus `github.com/Arnold1307/openwiki`, geklont am 16.11.). Bestandteile: `hub/` (Server und Web, Routen `/api/projects/{id}/context`, `/api/ref`, `/api/local/pages`, `/mcp`, Ereignis `wiki.updated`), `integrations/`, `skills/`, `openwiki/` (generierte Wiki-Seiten), CLI in TypeScript.
- `contextchat`: sauberer Stand, Remote `github.com/Arnold1307/contextchat`. Spring Boot, Packages `de.contextchat.*`. 13 Controller, 19 Services, 12 Entities, Flyway V7 bis V9. Eval-Export ist per `EvalExportPolicy` gesperrt.
- `company-brain`: Modulith `dev.openbrain.*` mit den Modulen `assistant`, `catalog`, `changes`, `drift`, `identity`, `ingestion`, `knowledge`, `platform`, `proposals`, `settings`. Flyway bis V18 (V19 reserviert für Plan 1). **67 uncommittete Änderungen** aus Plan 1 liegen im Arbeitsbaum; dieser Plan startet erst, wenn sie committet oder bewusst gestasht sind.

## Global Constraints

- Berechtigung: Jeder Lese-, Chat-, Agenten- und `/mcp`-Zugriff auf GitLab-Quellen geht durch `AccessScope` (GitLab-Rechte des Nutzers bzw. PAT). Keine Umgehung über Shared-Service-Konten.
- Isolation: Chats, Uploads, Zirkel, Agenten und persönliche MCP-Tokens hängen an `owner_id` und sind pro Nutzer getrennt.
- Keine Alt-Daten-Migration (ADR-003, „sauberer Neustart“). Keine ETL aus den alten Datenbanken.
- Ad-hoc-Uploads liegen in PostgreSQL (`UploadBlobStore`), nicht in MinIO/SeaweedFS.
- Eval-Export bleibt gesperrt bis zum Datenschutzbeschluss (WS-17 / ADR-005).
- Geheimnisse wie bisher über `TokenCipher`; kein Klartext in Log, Fehlertext oder API-Antwort.
- Neue Domänenbegriffe zuerst in `CONTEXT.md` (Kontext-Zirkel, Context-Ring, Ad-hoc-Upload, Agent).
- Vor jedem Task: `./mvnw verify` und `npm run check` in `company-brain` grün.

## Zielzuordnung

| Quelle | Ziel in company-brain | Anmerkung |
| --- | --- | --- |
| `openwiki/hub` Routen und MCP-Tools | Modul `wiki` (neu) | Verträge bleiben stabil, damit Coding-Agenten nichts umstellen müssen |
| `openwiki` CLI (Doku-Erzeugung) | Modul `docgen` (neu) | Läuft im Backend als Job, kein eigenes CLI-Binary |
| `openwiki/openwiki/` und `.claims/` | Indexierung im Modul `wiki` | bestehende Dateiformate einlesen |
| `contextchat` ChatService, RagService, ContextPromptBuilder | Modul `chat` und `context` | an `assistant` angleichen, nicht doppeln |
| `contextchat` ContextCircle*, ContextTemplate* | Modul `context` | Eigentümer über `owner_id` |
| `contextchat` FileController, DocumentTextExtractor | Modul `context` (Uploads) | `UploadBlobStore` auf PostgreSQL |
| `contextchat` Agent*, AgentSchedulerService | Modul `agent` | Ausführung unter dem Nutzer-AccessScope |
| `contextchat` McpClientService, McpServer*, McpUserToken* | Modul `mcpclient` | Token verschlüsselt speichern |
| `contextchat` WebSearchTool (SearXNG) | Modul `chat` | optional, per Einstellung aktivierbar |
| `contextchat` EvalCaseSelection*, EvalDatasetExporter | Modul `eval` (nur Auswahl) | Export gesperrt, siehe Constraints |
| `contextchat` TerminalService, FileCreationTool | **nicht übernehmen** | Sicherheitsrisiko, kein Bezug zum Ziel; im Plan als entfallen dokumentiert |
| `contextchat` MinioService | **entfällt** | durch PostgreSQL-Blobs ersetzt |
| `contextchat` AuthController, SecurityConfig, JWT | **entfällt** | Anmeldung über `identity` (GitLab-Konto) |

## Task 1: Entscheidungen festhalten

- [x] `CONTEXT.md` um die Begriffe Kontext-Zirkel, Context-Ring, Ad-hoc-Upload, Agent, Wiki-Seite ergänzen.
- [x] Zielzuordnung oben in `docs/superpowers/specs/` als Spec-Anhang übernehmen und mit `sdlc-plattform` abgleichen.
- [x] Entscheiden, ob `TerminalService` und `FileCreationTool` ersatzlos entfallen (Empfehlung: ja).

## Task 2: Datenmodell zusammenführen

- [x] Flyway-Migrationen aus `contextchat` (V7 bis V9) als Schema-Skizze lesen, nicht blind übernehmen.
- [x] Neue Migration `V20__context_circles_uploads_agents.sql` (nach Plan 1 V19): `context_circle`, `context_item`, `context_template`, `upload` (Blob als `bytea`), `agent_definition`, `agent_execution`, `mcp_user_token` (verschlüsselt).
- [x] Alle Tabellen mit `owner_id` und Index; Fremdschlüssel auf `app_user`.
- [ ] Test: `FlywayBaselineTest` bleibt grün (erfüllt); neuer V20-Migrationstest auf Testcontainers-PostgreSQL (`V20ContextCirclesUploadsAgentsIT`) fehlt noch.

## Task 3: Modul `context` (Kontext-Zirkel und Uploads)

- [x] Domäne und Ports: `ContextCircle`, `ContextItem`, `UploadBlobStore`-Port (`CircleJdbcRepository`, `UploadJdbcRepository`).
- [x] Adapter: JDBC-Repository und PostgreSQL-Blob-Store.
- [x] REST: Zirkel-CRUD und Upload (Größenlimit, Dateityp-Prüfung, Secret-Maskierung und Textextraktion).
- [x] Test: Fremder Nutzer erhält 404 auf fremde Zirkel und Uploads (`ContextAccessIT`).

## Task 4: Modul `chat` (Wissens-Chat)

- [x] `ChatContext` und `AssistantController`/`ChatController` erweitert (`circleId`, `uploadIds`, `webSearch`).
- [x] Retrieval über `knowledge` (pgvector) mit `AccessScope`-Filter; Kontext-Zirkel und `owner_id`-geprüfte Uploads ergänzen den Kontext.
- [x] SSE-Antwort wie bisher; Quellen am Chat-Message speichern (vgl. `V18__chat_message_source.sql` aus company-brain).
- [x] Optional: `SearxngWebSearch` gegen SearXNG, hinter Einstellung `SEARXNG_URL` (`open-brain.web-search.searxng-url`).
- [x] Test: Antwort enthält nur Quellen, auf die der Nutzer `AccessScope` bzw. `owner_id` hat (`ChatContextIT`, `SearxngWebSearchTest`).

## Task 5: Modul `agent` und `mcpclient`

- [x] Agenten-CRUD und Ausführung (`AgentController`, `AgentService`); Cron-Planung über `AgentService` unter dem Nutzer-`AccessScope`.
- [x] MCP-Client/Token-Verwaltung für externe Server (`McpTokenController`, `McpTokenService`, SSRF-Schutz in `McpTokenRules`); Tokens verschlüsselt über `TokenCipher`.
- [x] Test: Agent ohne Berechtigung auf eine Quelle erhält keine Daten daraus (`AgentIT`, `McpTokenIT`).

## Task 6: Modul `wiki` und `docgen` (aus openwiki)

- [x] Hub-Verträge als Contract-Tests festhalten: `/api/projects/{id}/context`, `/api/ref`, `/api/projects/{id}/ref`.
- [x] `wiki`: Wiki-Seiten aus `openwiki/**/*.md` und Repositories indexieren (`WikiService`, `WikiController`).
- [ ] `/mcp` mit Lesewerkzeugen gemäß Plan 4 fehlt noch: kein `McpController` und kein `McpToolDispatcher` im Code.
- [ ] `docgen`: Doku-Erzeugung aus Code als Job, Vorschlag über `proposals`, nie direkt ins Vault (Spec 2026-11-15, Ziel „Doku aus Code“). Noch nicht umgesetzt: kein Modul `docgen`, kein `GenerateProjectDocs`. Hängt an Plan 3.
- [x] Test: Vertragstests grün (`WikiRefRulesTest`, `WikiIT`).
- [ ] Test: Doku-Erzeugung schreibt nicht ohne Freigabe (`DocgenIT`) fehlt, weil `docgen` fehlt.

## Task 7: Frontend zusammenführen

- [x] Routen `chat`, `context`, `agents`, `wiki` in `frontend/src/features/` anlegen; Komponenten aus `contextchat/frontend` als Vorlage, nicht 1:1 kopieren.
- [x] Gemeinsames Design über `shared/tokens.css` und `texts.de.ts`.
- [x] Test: Vitest für Ring und Zirkel-Auswahl (`ChatPage.test.tsx`); `npm run check` grün.

## Task 8: Abschluss und Archivierung

- [x] Gesamter Test-Lauf: `./mvnw verify`, `npm run check`.
- [x] README und `CONTEXT.md` von company-brain aktualisieren; `openwiki` und `contextchat` erhalten ein Deprecation-Banner mit Verweis auf company-brain.
- [x] Auf GitHub beide Repos schreibgeschützt archivieren (`gh repo archive Arnold1307/openwiki --yes`, `gh repo archive Arnold1307/contextchat --yes` ausgeführt am 16.11.2026) und lokale Alt-Ordner bereinigen.

## Offene Fragen

1. Soll Task 6 (`docgen`) vor oder nach Plan 3 („Doku aus Code“) laufen? Plan 3 deckt denselben Funktionsumfang ab; Empfehlung: Plan 3 zuerst, Task 6 nimmt dann dessen Ergebnis.
2. Reihenfolge der Übernahme: Empfehlung `context` (Task 3) → `chat` (Task 4), weil Chat auf Zirkeln und Uploads aufsetzt.
3. Wer gibt die Archivierung auf GitHub frei?

## Verifikation

- Jeder Task endet mit grünem `./mvnw verify` und `npm run check`.
- Abschluss-Gate: `docker compose up` startet mit leerer `.env`, Einrichtung läuft durch, Chat beantwortet eine Frage aus einem Test-Vault mit Quelle, ein zweiter Nutzer sieht die Antwort nicht.
