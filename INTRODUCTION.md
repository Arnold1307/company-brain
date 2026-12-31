# company-brain — Einstieg für neue Mitwirkende

company-brain (Open Brain) verknüpft fachliche Notizen in einem GitLab-Vault
mit der technischen Dokumentation von Code-Projekten. Es hilft, Drift und
belegte Konflikte sichtbar zu machen, schlägt Änderungen am Vault aber nur
über einen menschlich freizugebenden Merge Request vor.

## Status und Umfang

Das aktuelle Produkt ist eine Wissensplattform: Quellenkatalog, Drift- und
Merge-Request-Prüfung, Code-Wiki, Code-zu-Dokumentation, Wissens-Chat,
Kontext-Zirkel, Uploads und Agenten. Spec-Freigabe und Datenschutzentscheidung
WS-17/ADR-005 sind noch offen. Die offline Drift-Evaluation enthält 40
synthetische Fälle und prüft primär Fixture-/Metrik-Verarbeitung; sie ist
kein Nachweis für die Qualität eines Live-Modells.

## Architektur

Die React-Oberfläche wird im Docker-Build in das Spring-Boot-Artefakt
eingebettet. Ein modularer Spring-Boot-Dienst bedient UI und APIs; PostgreSQL
mit pgvector speichert Katalog, Wissens- und Auditdaten. GitLab, KI-Provider,
company-mcp und optionale SearXNG-Suche werden über Integrationen angebunden.
Lesende Operationen laufen im jeweiligen `AccessScope`.

[Architekturdiagramm](docs/overview.svg) ·
[Domänenbegriffe](CONTEXT.md) ·
[Drift-Eval-Grenzen](docs/eval-drift.md) ·
[API- und Architekturdetails](README.md#aufbau).

![Angemeldeter company-brain-Admin mit aufgelöster Code-Wiki-Referenz](docs/screenshots/ui.png)

Das Bild zeigt den angemeldeten lokalen Admin mit einer aufgelösten Code-Wiki-Referenz, keine Login-Seite.
Der vollstaendige Produktbereich erfordert einen GitLab-Zugang und einen
dedizierten Test-Vault; siehe [Lokale Demo](docs/local-demo.md).

## Lokal starten

Voraussetzung ist Java 25; Docker Compose ist der empfohlene Einstieg.
Im Repository-Root `docker compose up -d --build` startet das Profil
`standalone` mit eigener Datenbank und Anwendung; optionale GitLab-, SearXNG-,
company-mcp- und KI-Gateway-Integrationen bleiben deaktiviert. Danach
`http://localhost:8080` öffnen und den Einrichtungscode
aus `docker compose logs app` verwenden. Optionale Werte (z. B. GitLab,
AI-Provider, Verschlüsselung, Tokens) stehen in `.env.example` und
`docker-compose.yml`; nicht gesetzte Schlüssel bleiben leer bzw. deaktivieren
die jeweilige Integration. Betriebsdetails und Collector-Konfiguration siehe
[README](README.md#start).

Für den gemeinsamen Betrieb mit company-mcp `OPEN_BRAIN_SPRING_PROFILES=integrated`
setzen und die passenden `COMPANY_MCP_*`- sowie
`OPEN_BRAIN_AI_GATEWAY_*`-Variablen konfigurieren. Die Gateway-Basis für
Modellaufrufe kommt aus `AI_BASE_URL` (im Container endet sie auf `/llm/v1`).

## Tests

Backend: `./mvnw verify` aus `backend/`.
Frontend: `npm run check` aus `frontend/`.
Optionaler Offline-Drift-Eval: `./mvnw verify -Peval` aus `backend/`.
Der Eval-Lauf macht keine Live-Modellaufrufe und sein deterministischer
No-finding-Baseline-Score ist nicht als Modellqualitätswert zu verstehen.

## Lesepfad

Beginne mit [README.md](README.md), den
[Produktentscheidungen](docs/superpowers/specs/2026-11-05-open-brain-design.md)
und [CONTEXT.md](CONTEXT.md). Für Tests [docs/eval-drift.md](docs/eval-drift.md)
und für aktuelle Architekturdetails die Modul-Dokumentation im Backend lesen.

## Engineering-Leitfaden und Agenten

- [Engineering- und Spezifikationsleitfaden](docs/engineering-guide.md)
- [Agent-Anweisungen](AGENTS.md)
- [Skills](.agents/skills/) und [Agents](.agents/agents/)
