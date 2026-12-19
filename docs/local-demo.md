# company-brain: lokale Demo und Testkonto

Architektur, Dokumentationsquellen und Änderungsregeln: [Engineering-Leitfaden](engineering-guide.md).

Diese Anleitung startet eine **eigene lokale Demo-Instanz** mit synthetischen
Seed-Daten. Sie verwendet einen eigenen Compose-Projektnamen, eigene Ports und
eigene Volumes; bestehende Container und Datenbanken werden nicht geändert.
Die Webanwendung und Datenbank lauschen nur auf `127.0.0.1`.

## Voraussetzungen und Start

Benötigt werden Docker Desktop mit Compose sowie Java 25 und Maven für den
Datensatzgenerator.

Im Verzeichnis `company-brain` die lokale, nicht versionierte `.env` anlegen:

```dotenv
OPEN_BRAIN_SPRING_PROFILES=standalone
OPEN_BRAIN_JOBS_ENABLED=false
OPEN_BRAIN_HTTP_PORT=18083
OPEN_BRAIN_DB_HOST_PORT=15433
DB_PASSWORD=local-demo-database-only
GITLAB_URL=http://demo-gitlab:8080
GITLAB_PAT=glpat-local-demo-token
LOCAL_DEMO_GITLAB_TOKEN=glpat-local-demo-token
AI_BASE_URL=http://demo-ai:8080/v1
AI_API_KEY=local-demo-ai-key
AI_CHAT_MODEL=local-demo-chat
AI_EMBEDDING_MODEL=local-demo-embedding
AI_EMBEDDING_DIMENSIONS=1024
LOCAL_DEMO_AI_KEY=local-demo-ai-key
COMPANY_BRAIN_SERVICE_TOKEN=<lokal-zufälliger-token>
```

`.env` ist von Git ignoriert; niemals Zugangsdaten in `.env.example`,
Dokumentation oder Commits eintragen. Im vorbereiteten lokalen `.env` stehen
auch `LOCAL_DEMO_EMAIL` und `LOCAL_DEMO_PASSWORD` des Testkontos. Diese Werte
beim ersten Setup-Wizard in die entsprechenden Felder kopieren. Einen zufälligen
Wert für `COMPANY_BRAIN_SERVICE_TOKEN` einsetzen. Der lokale GitLab-Token ist
ein wertloser synthetischer Token, den ausschließlich der interne Demo-Stub
akzeptiert. Der separate Projektname ist wichtig: er
verhindert die Wiederverwendung gleichnamiger Volumes anderer Compose-Projekte.
Die lokalen GitLab- und KI-Stubs sind nicht an Host-Ports veröffentlicht.
GitLab bietet wenige synthetische REST-Leseendpunkte, aber keinen Git-Clone
oder Schreibzugriff. Die KI gibt deterministische Demo-Antworten und lokale
1024-dimensionale Vektoren aus; sie ruft keinen externen Anbieter auf.

```powershell
docker compose --env-file .env -p company-brain-local-demo --profile local-demo up --build -d
docker compose --env-file .env -p company-brain-local-demo logs -f app
```

Warten, bis der App-Container „Started“ meldet, und
`http://localhost:18083` öffnen. Im ersten Setup-Wizard wird das lokale
Administrator-Konto erstellt. Der einmalige Einrichtungscode steht in den
App-Logs. Eine geeignete lokale Testidentität ist
`demo-admin@openbrain.local`; ein langes, nur lokal gespeichertes Passwort
festlegen. Beim Setup wird automatisch eine angemeldete Sitzung begonnen.
Für die GitLab-Schritte ausschließlich den lokalen Token
`glpat-local-demo-token` verwenden. Der Stub meldet genau das Testkonto und
stellt das synthetische Projekt `demo/knowledge-vault` bereit.

Im Setup-Wizard `demo/knowledge-vault` als Wissensbasis wählen. Die
KI-Einstellungen sind bereits über `.env` gesetzt, benötigen aber keine
Anbindung an einen echten Anbieter. Nach dem Speichern der Wissensbasis und
der persönlichen GitLab-Verbindung sind die geschützten Ansichten erreichbar.

Drei fiktive Wiki-Seiten lassen sich danach als gemeinsamer, reproduzierbarer
Snapshot in die App-Datenbank laden:

```powershell
python tools\seed_local_demo.py
```

Der Seed benötigt `COMPANY_BRAIN_SERVICE_TOKEN` aus der ignorierten `.env`.
Alle Seiten erhalten dieselbe synthetische Commit-ID, damit jede Seite über
den aktiven Snapshot auffindbar bleibt. Öffne danach
`http://localhost:18083/wiki` und löse zum Beispiel
`demo/knowledge-vault/wiki/drift-check.md` auf. Die Seiten enthalten nur
synthetische Inhalte; Änderungen an der lokalen Datenbank bleiben in den
eigenen Demo-Volumes. `OPEN_BRAIN_JOBS_ENABLED=false` verhindert, dass die App
einen Git-Clone vom REST-Stub anfordert; der Stub bietet absichtlich keinen
Git-Clone an.

Die Screenshots zeigen eine angemeldete Code-Wiki-Referenz sowie die
konfigurierte lokale Wissensbasis. Die GitLab- und KI-Endpunkte bleiben ausschließlich
synthetische lokale Stubs; eine produktive GitLab-Repository-Synchronisierung
wird nicht simuliert.

![Angemeldeter company-brain-Admin mit aufgelöster Code-Wiki-Referenz](screenshots/ui.png)

![Konfigurierte lokale Wissensbasis](screenshots/sources.png)

## Synthetische Testdaten

Das unabhängige Modul `data-init` erzeugt reproduzierbare Beispieldaten für
lokale Entwicklung:

```powershell
mvn -f data-init\pom.xml spring-boot:run
```

Im üblichen SDLC-Workspace landen die Dateien unter
`data-init\company-brain\dataset.json` und `manifest.txt` (neben den
Projekt-Repositories, nicht im Git-Arbeitsbaum). Der Datensatz
enthält drei vollständig fiktive Personas (Ada Stein, Ben Holtz, Clemens Roth)
und drei Beispielabläufe: Drift-Prüfung, Wiki-Referenz und lesende MCP-Suche.
Er enthält keine echten Nutzer oder Projektinhalte.

**Wichtig:** `data-init` schreibt JSON-Dateien auf die Festplatte. Mit den
Standardeinstellungen liegt der Zielordner zwei Ebenen oberhalb des
Modulverzeichnisses unter `data-init\company-brain`. Es lädt diese Inhalte
nicht in die laufende App-Datenbank und erzeugt auch keine Anmeldekonten.
Das Admin-Konto wird ausschließlich im Setup-Wizard angelegt.
Geschützte Produktbereiche und echte Repository-Daten benötigen zusätzlich
eine autorisierte GitLab-Verbindung und eine dafür freigegebene Testquelle.
Der Offline-Drift-Eval-Korpus mit 40 synthetischen Fällen ist separat und
läuft mit `mvn -f backend\pom.xml verify -Peval`; er ist kein Live-
GitLab- oder Live-Modelltest.

## Stoppen und zurücksetzen

```powershell
docker compose --env-file .env -p company-brain-local-demo --profile local-demo down
```

Das stoppt nur die Demo-Container; das lokale Konto und dessen Daten bleiben
in den eigenen Demo-Volumes erhalten. Für einen vollständigen Reset **nur
dieser Demo**:

```powershell
docker compose --env-file .env -p company-brain-local-demo --profile local-demo down -v
```

`-v` löscht das lokale Demo-Konto und alle Demo-Daten unwiderruflich. Niemals
einen anderen Compose-Projektnamen oder `docker volume prune` zum Aufräumen
verwenden. Die synthetischen Dateien können separat mit
`Remove-Item ..\data-init\company-brain\dataset.json,
..\data-init\company-brain\manifest.txt` aus dem Repository-Verzeichnis
entfernt und neu generiert werden.
