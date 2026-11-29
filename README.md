# company-brain (Open Brain)

Zeigt, wo die fachliche Doku und der Code eines Projekts auseinanderlaufen. Open Brain liest ein fachliches **Vault** (GitLab-Projekt mit Notizen, Branch `main`) und die zugehörigen **Code-Projekte** (Changelog, README, Doku auf `developBranch` und `liveBranch`) und meldet **Befunde**: Widersprüche oder Lücken, jeweils mit wörtlichen Zitaten als Beleg. Änderungen am Vault werden nur als **Vorschlag** über Branch und Merge Request eingebracht und von einer Person freigegeben.

Rolle im SDLC-Workspace (ADR-003, konsolidiert): Einheitliche Wissens-Plattform für Code-Wiki (`wiki`), Abweichungsprüfung (`drift`), Wissens-Chat mit Context-Ring, Kontext-Zirkeln, Ad-hoc-Uploads und Agenten. `POST /mcp` ist der lesende JSON-RPC-Server (`brain_search`, `brain_resolve_wiki_ref`, `brain_read_document`, `brain_list_projects`) unter `AccessScope`. Noch nicht umgesetzt: Doku-Erzeugung aus Code (`docgen`). Gesamtbild: [`sdlc-plattform/PROJEKTUEBERSICHT.md`](../sdlc-plattform/PROJEKTUEBERSICHT.md).

## Funktionen

- **Katalog der Quellen:** Vault und Projekte mit ihren Refs (`main`, `develop`, `live`) und Commit-Ständen; der letzte gute Stand bleibt aktiv, wenn ein Sync fehlschlägt.
- **Drift-Prüfung:** Befunde nur mit prüfbarem Zitat; Befunde ohne Beleg werden verworfen.
- **Live-Status:** Ob ein Eintrag schon im `liveBranch` angekommen ist („noch nicht live“ bzw. „live seit“), verglichen über den Dateiinhalt.
- **Go-live-Warnung:** Warnt vor Änderungen, die live gehen; entscheidet nicht.
- **Vorschläge:** Änderungen am Vault über Branch und MR mit menschlicher Freigabe.
- **Code-Wiki (`wiki`):** Commit-genaue Auflösung von Wiki-Referenzen (`/api/ref`, `/api/projects/{id}/ref`), deterministische `.tar.gz`-Kontext-Archive (`/api/projects/{id}/context?sha=…`), Indexierung von `wiki/**/*.md` sowie dienst-authentifizierter Schreib-/Lesepfad für Seiten mit `spec_ref` (`POST/GET /api/local/pages` mit `X-Company-Brain-Token`) inklusive Versand des Ereignisses `wiki.updated` (`sdlc-event/v1`) an `company-mcp` und OpenTelemetry-Tracing.
- **Wissens-Chat, Kontext-Zirkel, Ad-hoc-Uploads & Agenten (`context`, `assistant`, `agent`, `mcpclient`):** Chat mit sichtbarem Context-Ring, gespeicherten Kontext-Zirkeln, PostgreSQL-gestützten Ad-hoc-Uploads (`bytea`, nur als Chat-Anhang; Suche-Indexierung offen), optionaler SearXNG-Websuche, manuell oder per Cron-Zeitplan gestarteten Agenten unter dem Nutzer-`AccessScope` (Webhook-Auslöser noch nicht verfügbar) sowie verschlüsselten persönlichen MCP-Tokens (`/api/mcp-tokens`).
- **Konten & Einrichtung (`identity`, `settings`, `setup`):** Geführte Ersteinrichtung im Browser (Einmal-Code), eigene Benutzerverwaltung, optional Entra ID; GitLab-Zugriff pro Person über eine verschlüsselt gespeicherte GitLab-Verbindung (`AccessScope`).

Begriffe und ihre Namen im Code: [`CONTEXT.md`](CONTEXT.md). Design und Pläne: [`docs/superpowers/specs/2026-11-05-open-brain-design.md`](docs/superpowers/specs/2026-11-05-open-brain-design.md), [`docs/superpowers/plans/2026-11-05-open-brain.md`](docs/superpowers/plans/2026-11-05-open-brain.md), [`docs/superpowers/specs/2026-11-15-einfacher-start-und-doku-bruecke-design.md`](docs/superpowers/specs/2026-11-15-einfacher-start-und-doku-bruecke-design.md), [`docs/superpowers/plans/2026-11-16-plan-5-konsolidierung-wissensplattform.md`](docs/superpowers/plans/2026-11-16-plan-5-konsolidierung-wissensplattform.md).

## Aufbau

| Teil | Technik |
|---|---|
| Backend | Java 25, Spring Boot 4.1.2 (Spring Modulith 2.1.2), Module `catalog`, `ingestion`, `drift`, `changes`, `proposals`, `knowledge`, `assistant`, `identity`, `platform`, `settings`, `setup`, `context`, `agent`, `mcpclient`, `mcp`, `wiki`, `demo` |
| Frontend | React 19, TypeScript, Vite (Ansichten: Heute, Befunde, Go-live, Vorschläge, Wissens-Chat mit Context-Ring, Kontext-Zirkel & Uploads, Agenten & MCP, Code-Wiki, Vault, Projekte, Konten) |
| Datenbank | PostgreSQL 17 mit `pgvector` (Compose-Dienst `db`, Flyway V1–V20) |

## Start

```bash
docker compose up -d --build
```

Danach `http://localhost:8080` im Browser öffnen und den Einrichtungscode aus `docker compose logs app` eingeben. Optional können alle Einstellungen vorab über Umgebungsvariablen (siehe [`.env.example`](.env.example)) gesetzt werden.

Backend allein (aus `backend/`): `./mvnw verify`. Frontend allein (aus `frontend/`): `npm run check`. Java 25 ist Voraussetzung.

## Evaluation

Offline-Korpus mit 40 synthetischen Fällen für die Drift-Erkennung: `./mvnw verify -Peval` (aus `backend/`), Bericht unter `backend/target/eval/drift-report.md`. Ein Live-Modelllauf ist bewusst nicht enthalten; er braucht einen freigegebenen Anbieter, Zugangsdaten und Budget. Details: [`docs/eval-drift.md`](docs/eval-drift.md).

## Offen

- Fachliche Freigabe der Spec (Status „Entwurf“).
- Datenschutzbeschluss (WS-17 / ADR-005) vor einer Freischaltung von Eval-Exporten.
- Doku-Erzeugung aus Code (`docgen`) als Job mit MR-Vorschlag: noch nicht umgesetzt (Plan 3 / Plan 5, Task 6).
- `POST /mcp` (JSON-RPC 2.0, Modul `mcp`): umgesetzt. Werkzeuge `brain_search`, `brain_resolve_wiki_ref`, `brain_read_document`, `brain_list_projects`, nur lesend und nur im `AccessScope` des Aufrufers.
- Agenten-Webhook-Auslöser: noch nicht umgesetzt.
- Ad-hoc-Uploads in die Suche indexieren: noch nicht umgesetzt; PDFs werden nicht extrahiert.
