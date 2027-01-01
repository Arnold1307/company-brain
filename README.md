# company-brain (Open Brain)

Zeigt, wo die fachliche Doku und der Code eines Projekts auseinanderlaufen. Open Brain liest ein fachliches **Vault** (GitLab-Projekt mit Notizen, Branch `main`) und die zugehörigen **Code-Projekte** (Changelog, README, Doku auf `developBranch` und `liveBranch`) und meldet **Befunde**: Widersprüche oder Lücken, jeweils mit wörtlichen Zitaten als Beleg. Änderungen am Vault werden nur als **Vorschlag** über Branch und Merge Request eingebracht und von einer Person freigegeben.

Rolle im SDLC-Workspace (ADR-003, konsolidiert): Einheitliche Wissens-Plattform für Code-Wiki (`wiki`), Abweichungsprüfung (`drift`), Merge-Request-Prüfung (`review`), Code-zu-Doku-Erzeugung (`docgen`), Wissens-Chat mit Context-Ring, Kontext-Zirkeln, Ad-hoc-Uploads und Agenten. `POST /mcp` ist der lesende JSON-RPC-Server (`brain_search`, `brain_resolve_wiki_ref`, `brain_read_document`, `brain_list_projects`, `brain_context_for_files`) unter `AccessScope`. Gesamtbild: [`sdlc-plattform/PROJEKTUEBERSICHT.md`](../sdlc-plattform/PROJEKTUEBERSICHT.md).

Für MCP-Clients lässt sich im eigenen Profil ein persönlicher Zugang erstellen und einmalig kopieren. Das Token gilt 30 Tage, ist dort widerrufbar und authentifiziert ausschließlich `POST /mcp` mit den aktuellen GitLab-Rechten des Kontos; bei Kontodeaktivierung wird es widerrufen. Dafür muss eine nutzbare persönliche GitLab-Verbindung bestehen. Die Speicherung erfolgt nur als Hash. Browser-Sitzungen und ihr CSRF-Schutz bleiben unverändert.

## Einstieg

Für Onboarding siehe [INTRODUCTION.md](INTRODUCTION.md). Das Diagramm zeigt
Browser, Backend, Datenbank und Integrationen:
[Architekturübersicht](docs/overview.svg).

![Code-Wiki mit aufgelöster Referenz auf eine Vault-Seite](docs/screenshots/ui.png)

**Code-Wiki:** Eine Referenz wird auf den genauen Commit aufgelöst. „Unverändert“ heißt, dass die Seite seitdem gleich geblieben ist.

![Auswahl von Wissensbasis und Code-Projekten](docs/screenshots/sources.png)

**Quellen:** Ein Wissensprojekt wird mit den zugehörigen Code-Projekten verglichen.

Beide Bilder zeigen das lokale Demo-System mit erfundenen Daten. Für echte Daten
braucht es GitLab-Zugriff und ein Vault; siehe [Lokale Demo](docs/local-demo.md).

## Funktionen

- **Katalog der Quellen:** Vault und Projekte mit ihren Refs (`main`, `develop`, `live`), Commit-Ständen und optionalen `codePaths` für `docgen`; der letzte gute Stand bleibt aktiv, wenn ein Sync fehlschlägt.
- **Drift-Prüfung:** Befunde nur mit prüfbarem Zitat; Befunde ohne Beleg werden verworfen.
- **Dateiprämissen:** Personen können für eine lesbare Quelle und einen Ref festhalten, dass ein Repository-Pfad existieren soll. Das System unterscheidet `HOLDS`, `BROKEN`, `DORMANT` und `UNCHECKABLE`; ein fehlgeschlagener Sync wird nie als Beleg für eine fehlende Datei gewertet.
- **Merge-Request-Prüfung (`review`):** `POST /api/reviews/merge-request` mit `X-Company-Brain-Token` (`COMPANY_BRAIN_SERVICE_TOKEN`). Der Endpunkt bleibt während der Einrichtung erreichbar. Open Brain sucht Spezifikationen und Fachnotizen und lässt die KI nur Widersprüche melden, deren Zitat in einer gefundenen Notiz steht. `ok: true` nur, wenn Wissen gefunden wurde und kein belegtes Konfliktzitat vorliegt. Sonst `ok: false` mit `reasons` (`SPEC_CONFLICT`, `NO_MATCHING_KNOWLEDGE`, `SETUP_REQUIRED`, `AI_UNAVAILABLE`, `UNVERIFIED`, `SECRET`). Fehlendes oder falsches Token ist 401 `UNAUTHENTICATED`, ein fehlender oder zu großer Diff (über 200000 Zeichen) ist 400 `DIFF_REQUIRED` bzw. `DIFF_TOO_LARGE`, jeweils mit `ok: false`. Die Pipeline (`Arnold1307/Pruefstand`, Modul `pruefstand.brain_review`) verdrahtet den Endpunkt opt-in über `COMPANY_BRAIN_URL` und `COMPANY_BRAIN_TOKEN`.
- **Doku aus Code (`docgen`):** Erzeugt über `/doku` bzw. `POST /api/doc-runs` (`SPEC`, `TECH_DOCS`, `CHANGE_EXPLAINER`) Dokumentationssätze aus konfigurierten Code-Pfaden, maskiert Secrets vor dem Modellaufruf, vergleicht Läufe im zweispaltigen Diff (`/api/doc-runs/{id}/diff`), exportiert ZIPs (`/export.zip`) und schlägt Änderungen ins Vault vor, ohne manuell gepflegte Notizen ohne `generated: true` zu überschreiben (`409 DOCGEN_CONFLICT`).
- **Live-Status:** Ob ein Eintrag schon im `liveBranch` angekommen ist („noch nicht live“ bzw. „live seit“), verglichen über den Dateiinhalt.
- **Go-live-Warnung:** Warnt vor Änderungen, die live gehen; entscheidet nicht.
- **Vorschläge:** Änderungen am Vault über Branch und MR mit menschlicher Freigabe.
- **Code-Wiki (`wiki`):** Commit-genaue Auflösung von Wiki-Referenzen (`/api/ref`, `/api/projects/{id}/ref`), deterministische `.tar.gz`-Kontext-Archive (`/api/projects/{id}/context?sha=…`), Indexierung von `wiki/**/*.md` sowie dienst-authentifizierter Schreib-/Lesepfad für Seiten mit `spec_ref` (`POST/GET /api/local/pages` mit `X-Company-Brain-Token`) inklusive Versand des Ereignisses `wiki.updated` (`sdlc-event/v1`) an `company-mcp` und OpenTelemetry-Tracing.
- **Wissens-Chat, Kontext-Zirkel, Ad-hoc-Uploads & Agenten (`context`, `assistant`, `agent`, `mcpclient`):** Chat mit sichtbarem Context-Ring, gespeicherten Kontext-Zirkeln, PostgreSQL-gestützten Ad-hoc-Uploads (`bytea` plus Volltext-Chunks in `upload_chunk`, PDF-Textextraktion über Apache PDFBox, Secret-Maskierung und Suche unter `GET /api/context/uploads/search`), optionaler SearXNG-Websuche, manuell, per Cron-Zeitplan oder per HMAC-SHA256-signiertem Webhook (`POST /hooks/agents/{token}` mit `X-Agent-Signature-256`, Secret-Rotation und Rate-Limit) gestarteten Agenten unter dem Nutzer-`AccessScope` mit Laufzeitgrenze (geprüft vor jedem Schritt; nach einem Neustart endet ein angefangener Lauf als fehlgeschlagen) sowie verschlüsselten persönlichen MCP-Tokens (`/api/mcp-tokens`).
- **Konten & Einrichtung (`identity`, `settings`, `setup`):** Geführte Ersteinrichtung im Browser (Einmal-Code), eigene Benutzerverwaltung, optional Entra ID; GitLab-Zugriff pro Person über eine verschlüsselt gespeicherte GitLab-Verbindung (`AccessScope`).

Begriffe und ihre Namen im Code: [`CONTEXT.md`](CONTEXT.md). Design und Pläne: [`docs/superpowers/specs/2026-11-05-open-brain-design.md`](docs/superpowers/specs/2026-11-05-open-brain-design.md), [`docs/superpowers/plans/2026-11-05-open-brain.md`](docs/superpowers/plans/2026-11-05-open-brain.md), [`docs/superpowers/specs/2026-11-15-einfacher-start-und-doku-bruecke-design.md`](docs/superpowers/specs/2026-11-15-einfacher-start-und-doku-bruecke-design.md), [`docs/superpowers/plans/2026-11-16-plan-5-konsolidierung-wissensplattform.md`](docs/superpowers/plans/2026-11-16-plan-5-konsolidierung-wissensplattform.md).

## Aufbau

| Teil | Technik |
|---|---|
| Backend | Java 25, Spring Boot 4.2.1 (Spring Modulith 2.2.0, Spring AI 2.1.1), Module `catalog`, `ingestion`, `drift`, `changes`, `proposals`, `knowledge`, `assistant`, `identity`, `platform`, `settings`, `setup`, `context`, `agent`, `mcpclient`, `mcp`, `wiki`, `review`, `docgen`, `demo` |
| Frontend | React 19, TypeScript, Vite (Ansichten: Heute, Befunde, Go-live, Vorschläge, Doku aus Code, Wissens-Chat mit Context-Ring, Kontext-Zirkel & Uploads, Agenten & MCP, Code-Wiki, Vault, Projekte, Konten) |
| Datenbank | PostgreSQL 17 mit `pgvector` (Compose-Dienst `db`, Flyway V1–V26 inkl. `V26__file_premise.sql`) |

## Start

```bash
docker compose up -d --build
```

Danach `http://localhost:8080` im Browser öffnen und den Einrichtungscode aus `docker compose logs app` eingeben. Optional können alle Einstellungen vorab über Umgebungsvariablen (siehe [`.env.example`](.env.example)) gesetzt werden. Im Profil `prod` lehnt `ProductionSecurityGuard` das Standard-Passwort `openbrain` und einen fehlenden `ENCRYPTION_KEY` ab. Hinter einem eigenen Reverse-Proxy muss dessen Adresse oder Netz in `OPEN_BRAIN_TRUSTED_PROXIES` stehen, sonst gilt das Anmeldelimit für alle Personen gemeinsam; `compose.prod.yml` setzt das für Caddy im Docker-Netz bereits. Das produktive VPS-Deployment mit Auto-HTTPS beschreibt [`sdlc-plattform/deploy/vps/README.md`](../sdlc-plattform/deploy/vps/README.md).

### Lokaler Testadmin und Testdaten

Beim Bootstrap kann ein lokales Testkonto wie `demo-admin@openbrain.local`
angelegt werden; das Passwort wird lokal gesetzt und ist kein gemeinsamer
Seed-Wert. Fuer geschuetzte Produktbereiche muessen Einrichtung, GitLab-Zugang
und ein dedizierter Test-Vault abgeschlossen sein. Keine Platzhalter-Tokens als
echte GitLab-Zugangsdaten verwenden. Die Offline-Drift-Evaluation nutzt 40
synthetische Faelle (`./mvnw verify -Peval` in `backend/`). Details:
[docs/local-demo.md](docs/local-demo.md).

Ist Host-Port 5432 belegt, die Datenbank nur auf dem Host umbiegen und `docker-compose.yml` unverändert lassen:

```yaml
services:
  db:
    ports: !override
      - "127.0.0.1:5433:5432"
```

Start dann mit `docker compose -f docker-compose.yml -f compose.db-port.yml up -d --build`. Im Container bleibt die Adresse `db:5432`.

Dieses Compose exportiert keine Traces und keine Metriken (`OTEL_TRACES_EXPORT_ENABLED` und `OTEL_METRICS_EXPORT_ENABLED` sind `false`). Im Container ist `localhost:4318` kein Collector. Traces nur einschalten, wenn die URL erreichbar ist, zum Beispiel `OTEL_TRACES_EXPORT_ENABLED=true` und `OTEL_TRACES_ENDPOINT=http://otel-collector:4318/v1/traces`. `OTEL_EXPORTER_OTLP_ENDPOINT` hier nicht auf eine Trace-URL setzen: Micrometer hängt daran `/v1/metrics` an. Der Golden Path setzt den Trace-Export für company-brain selbst. Prometheus bleibt unter `/actuator/prometheus` (Rolle ADMIN).

Backend allein (aus `backend/`): `./mvnw verify`. Frontend allein (aus `frontend/`): `npm run check`. Java 25 ist Voraussetzung.
Git-basierte Tests erzeugen temporäre Bare-Repositories; für deren Zugriffe wird
`--git-dir` explizit angegeben, damit sie auch mit `safe.bareRepository=explicit`
funktionieren. Gezielt ausführbar sind sie mit
`./mvnw -Dtest=DemoReposTest,GitCodeReaderTest test` (PowerShell:
`.\mvnw.cmd '-Dtest=DemoReposTest,GitCodeReaderTest' test`).

## Evaluation

Offline-Korpus mit 40 synthetischen Fällen für die Drift-Erkennung: `./mvnw verify -Peval` (aus `backend/`), Bericht unter `backend/target/eval/drift-report.md`. Ein Live-Modelllauf ist bewusst nicht enthalten; er braucht einen freigegebenen Anbieter, Zugangsdaten und Budget. Details: [`docs/eval-drift.md`](docs/eval-drift.md).

## Entwicklung und Tests

Java 25 ist erforderlich. Backend-Tests aus `backend/` mit `./mvnw verify`,
Frontend-Prüfung aus `frontend/` mit `npm run check`. Der synthetische
Drift-Eval-Lauf ist separat: `./mvnw verify -Peval` aus `backend/`.
Live-Modell-Evaluation ist keine Standardprüfung und erfordert freigegebenen
Provider, Zugangsdaten und Budget. Konfiguration erfolgt über `.env.example`
oder Umgebungsvariablen; Schlüssel nicht in Git einchecken.

## Offen

- Fachliche Freigabe der Spec (Status „Entwurf“).
- Datenschutzbeschluss (WS-17 / ADR-005) vor einer Freischaltung von Eval-Exporten.
- `POST /mcp` (JSON-RPC 2.0, Modul `mcp`): umgesetzt. Werkzeuge `brain_search`, `brain_resolve_wiki_ref`, `brain_read_document`, `brain_list_projects`, `brain_context_for_files` (Fachdoku und Code-Wiki zu bis zu 10 Dateipfaden vor einer Änderung), nur lesend und nur im `AccessScope` des Aufrufers.

## Mitwirken und Sicherheit

- **`main` ist geschützt.** Nur der Inhaber `Arnold1307` kann dort pushen oder Pull Requests mergen. Force-Push und Löschen von `main` sind für alle gesperrt.
- **Änderungen von anderen** laufen über einen eigenen Branch oder Fork und einen Pull Request. Zuständig für das Review ist laut [CODEOWNERS](.github/CODEOWNERS) der Inhaber.
- **Keine Geheimnisse ins Repo.** `.env`-Dateien und private Schlüssel sind per `.gitignore` ausgeschlossen; Secret Scanning mit Push Protection ist eingeschaltet.
- **Sicherheitslücken** bitte vertraulich melden: [SECURITY.md](SECURITY.md).

## Engineering-Leitfaden und Agenten

- [Engineering- und Spezifikationsleitfaden](docs/engineering-guide.md)
- [Agent-Anweisungen](AGENTS.md)
- [Skills](.agents/skills/) und [Agents](.agents/agents/)
