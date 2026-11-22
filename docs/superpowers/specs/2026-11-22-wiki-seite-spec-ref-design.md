# Design: Wiki-Seite mit `spec_ref` (Golden Path, Schritt 7)

**Status:** umgesetzt in `79407e9` (auf `origin/main`), nachträglich dokumentiert am 22.11.2026.
**Auslöser:** Golden-Path-Schritt 7 musste entfernt werden, weil company-brain keine Wiki-Seite mit Spec-Bezug schreiben konnte (`sdlc-plattform` `7ad38fa`). Schritt 7 ist in `sdlc-plattform` `bf19163` wieder aktiviert.

## Zweck

Nach dem Merge eines Features legt der Golden Path eine Wiki-Seite an, die auf die freigegebene Spec verweist (`ref`, `version`, `checksum`). Damit lässt sich im Nachweis belegen, dass Code, Doku und Spec zusammenhängen (AK-1 in `golden-path/steps/evidence.py`).

## Ziele

- Eine Seite mit `spec_ref` ist über `GET /api/local/pages` (Dienst-Token) lesbar. Über `/api/ref` ist sie bewusst nicht sichtbar (siehe Entscheidungen).
- Der Schreibvorgang löst ein Ereignis `wiki.updated` aus, das company-mcp für den Nachweis braucht.
- Jeder Schritt ist über Trace-ID nachverfolgbar.

## Nicht-Ziele

- Keine Bearbeitung von Seiten, die aus Git synchronisiert werden.
- Keine Benutzeranmeldung für Dienste. Dienste nutzen ein eigenes Token.

## Randbedingungen

- Git-Sync ist die Wahrheit für synchronisierte Dokumentation (`source_snapshot`, ADR-003). Lokale Seiten sind eine zweite Quelle daneben.
- company-brain hatte keine Dienst-Identität. company-mcp hat dafür bereits Dienst-Token pro Mandant, gespeichert als SHA-256-Hash (`V27__tenant_service_tokens.sql`).
- company-brain hatte keine OpenTelemetry-Anbindung. SpecLab nutzt `spring-boot-starter-opentelemetry`.

## Varianten

| | A: Commit ins Git-Repo | B: Datenbank von company-brain |
|---|---|---|
| Wahrheit | Git bleibt einzige Quelle | Zweite Quelle neben Git |
| `/api/ref` | unverändert | muss lokale und synchronisierte Seiten zusammenführen |
| Rechte | company-brain bräuchte Schreibrechte bei GitLab (hat es nie gehabt) | keine zusätzlichen Rechte |
| Aufwand | hoch | gering |

**Gewählt: B.** Das ist derselbe Weg, den das alte Code-Wiki gegangen ist, und er hält den Vertrag mit den Golden-Path-Schritten stabil. A bleibt als Ziel offen.

## Entwurf

**Schreiben:** `POST /api/local/pages`
- Auth: Header `X-Company-Brain-Token`, Vergleich über `MessageDigest.isEqual`. Ohne konfiguriertes Token oder mit falschem Token: 401.
- Pflicht: `spec_ref` (`ref`, `version`, `checksum`). Fehlt es, antwortet der Dienst mit 400.
- Pflichtfelder der Seite: `projectPath`, `page`, `sha`, `title`, `body`. Optional: `changedSince`.
- Antwort 201 mit Projekt, Pfad, `spec_ref`, gerendertem Markdown, Ereignis-Envelope, Zustellstatus und Empfangsbeleg.
- Der `spec_ref` wird im Frontmatter der Seite gespeichert.

**Lesen:** `GET /api/local/pages?ref=…&project=…&since=…` (gleicher Token). Löst lokale Seiten nach denselben Regeln wie `/api/ref` auf, inklusive `changedSince`. `/api/ref` liest nur Quellen aus dem Katalog (`currentSources()`), lokale Quellen stehen dort nicht, also liefert es lokale Seiten nicht aus.

**Ereignis:** `wiki.updated` an `COMPANY_MCP_EVENTS_URL`, mit Tenant-ID und Dienst-Token von company-mcp. Trace-ID kommt aus `X-SDLC-Trace-Id` oder `traceparent`.

**Tracing:** `spring-boot-starter-opentelemetry`, Abtastrate über `SDLC_TRACE_SAMPLING` (Standard 1.0).

**Konfiguration (Umgebungsvariablen):** `COMPANY_BRAIN_SERVICE_TOKEN`, `COMPANY_MCP_EVENTS_URL`, `COMPANY_MCP_SERVICE_TOKEN`, `COMPANY_MCP_TENANT_ID`.

## Entscheidungen, die ich getroffen habe

- Lokale Seiten werden in `source` mit eigenem `gitlab_path` abgelegt, damit sie nicht mit echten GitLab-Quellen kollidieren. Dadurch sind sie für Nutzer über `/api/ref` unsichtbar. Das ist gewollt: Lokale Seiten sind nur für Dienste lesbar. Wer sie für Menschen sichtbar machen will, braucht einen eigenen Lesepfad.
- Die Felder `version` und `checksum` werden unverändert gespeichert und nicht gegen die Spec geprüft. Das macht der Golden Path.

## Zustellung von `wiki.updated`

- Ist der Ereignisweg nicht konfiguriert, meldet der Dienst `eventDelivery: "skipped"` und loggt eine Warnung mit den Namen der fehlenden Einstellungen (nie die Werte).
- Schritt 7 im Golden Path prüft `eventDelivery == "sent"`. Bei `skipped` oder `failed` bricht er ab, weil AK-1 ohne Ereignis nicht belegt ist.

## Rangfolge

Lokale und synchronisierte Seiten liegen in getrennten Quellen. Sie kollidieren nicht. Über `/api/ref` sieht ein Nutzer nur die synchronisierten Seiten; über `/api/local/pages` nur die lokalen.

## Offen

- **Live-Lauf:** Der Golden Path wurde nicht gegen den Docker-Stack mit echten Zugangsdaten durchlaufen.
- **Lesbarkeit für Menschen:** Lokale Seiten sind nur für Dienste lesbar. Das ist eine bewusste Entscheidung, muss aber vor einer Freigabe bestätigt werden.
- **Gateway-Änderungen:** Unkommittierte Änderungen in company-brain (AI-Gateway) und company-mcp gehören nicht zu diesem Design.
