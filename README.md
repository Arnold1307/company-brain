# company-brain (Open Brain)

Zeigt, wo die fachliche Doku und der Code eines Projekts auseinanderlaufen. Open Brain liest ein fachliches **Vault** (GitLab-Projekt mit Notizen, Branch `main`) und die zugehörigen **Code-Projekte** (Changelog, README, Doku auf `developBranch` und `liveBranch`) und meldet **Befunde**: Widersprüche oder Lücken, jeweils mit wörtlichen Zitaten als Beleg. Änderungen am Vault werden nur als **Vorschlag** über Branch und Merge Request eingebracht und von einer Person freigegeben.

Rolle im SDLC-Workspace (ADR-003, konsolidiert): Einheitliche Wissens-Plattform für Code-Wiki (`wiki`), Code-zu-Doku (`docgen`), Abweichungsprüfung (`drift`), Wissens-Chat mit Context-Ring, Kontext-Zirkeln, Ad-hoc-Uploads und Agenten sowie `/mcp`-Server. Gesamtbild: [`sdlc-plattform/PROJEKTUEBERSICHT.md`](../sdlc-plattform/PROJEKTUEBERSICHT.md).

## Funktionen

- **Katalog der Quellen:** Vault und Projekte mit ihren Refs (`main`, `develop`, `live`) und Commit-Ständen; der letzte gute Stand bleibt aktiv, wenn ein Sync fehlschlägt.
- **Drift-Prüfung:** Befunde nur mit prüfbarem Zitat; Befunde ohne Beleg werden verworfen.
- **Live-Status:** Ob ein Eintrag schon im `liveBranch` angekommen ist („noch nicht live“ bzw. „live seit“), verglichen über den Dateiinhalt.
- **Go-live-Warnung:** Warnt vor Änderungen, die live gehen; entscheidet nicht.
- **Vorschläge:** Änderungen am Vault über Branch und MR mit menschlicher Freigabe.
- **Konten:** Eigene Benutzerverwaltung, optional Entra ID; GitLab-Zugriff pro Person über eine verschlüsselt gespeicherte GitLab-Verbindung.

Begriffe und ihre Namen im Code: [`CONTEXT.md`](CONTEXT.md). Design und Pläne: [`docs/superpowers/specs/2026-11-05-open-brain-design.md`](docs/superpowers/specs/2026-11-05-open-brain-design.md), [`docs/superpowers/plans/2026-11-05-open-brain.md`](docs/superpowers/plans/2026-11-05-open-brain.md), [`docs/superpowers/specs/2026-11-15-einfacher-start-und-doku-bruecke-design.md`](docs/superpowers/specs/2026-11-15-einfacher-start-und-doku-bruecke-design.md).

## Aufbau

| Teil | Technik |
|---|---|
| Backend | Java 25, Spring Boot 4.1.2, Module `catalog`, `ingestion`, `drift`, `changes`, `proposals`, `knowledge`, `assistant`, `identity`, `platform` |
| Frontend | React 19 |
| Datenbank | PostgreSQL (Compose-Dienst `db`) |

## Start

```bash
cp .env.example .env   # Geheimnisse eintragen, Schlüssel z. B. per `openssl rand -base64 32`
docker compose up -d --build
```

- Konfiguration: Standard ist `backend/config/open-brain.example.yaml`; eine eigene Datei per `OPEN_BRAIN_CONFIG_FILE` in `.env` setzen.
- Pflicht in `.env`: `OPEN_BRAIN_TOKEN_KEYS`, `OPEN_BRAIN_GITLAB_SERVICE_TOKEN`, `OPEN_BRAIN_WEBHOOK_SECRET`, `OPEN_BRAIN_AI_KEY`. Fehlt eine, bricht `docker compose` mit Hinweis ab.

- App: `http://localhost:8080`
- Datenbank: `localhost:5432`, DB `openbrain`, Benutzer `openbrain`, Passwort aus `OPEN_BRAIN_DB_PASSWORD` (Standard nur für lokal)

Backend allein (aus `backend/`): `./mvnw verify`. Java 25 ist Voraussetzung.

## Evaluation

Offline-Korpus mit 40 synthetischen Fällen für die Drift-Erkennung: `./mvnw verify -Peval` (aus `backend/`), Bericht unter `backend/target/eval/drift-report.md`. Ein Live-Modelllauf ist bewusst nicht enthalten; er braucht einen freigegebenen Anbieter, Zugangsdaten und Budget. Details: [`docs/eval-drift.md`](docs/eval-drift.md).

## Offen

- Fachliche Freigabe der Spec (Status „Entwurf“).
- MCP-Anbindung an contextchat Ende-zu-Ende belegen (ADR-003).
