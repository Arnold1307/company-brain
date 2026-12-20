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

Drei fiktive Wiki-Seiten aus dem bisherigen Funktionsbeispiel und drei
LumenPay-Fachseiten lassen sich danach gemeinsam mit dem vollständigen lokalen
Demo-Datensatz laden:

```powershell
python tools\seed_local_demo.py
```

Der Seed benötigt `COMPANY_BRAIN_SERVICE_TOKEN`, `LOCAL_DEMO_EMAIL` und
`LOCAL_DEMO_PASSWORD` aus der ignorierten `.env`. Er meldet sich am lokalen
Demo-Konto an, konfiguriert neben dem Vault genau ein fiktives Projekt
(`demo/lumenpay-checkout`) und schreibt weitere Beispieldaten ausschließlich
in die lokale Demo-Datenbank. Er bricht ab, wenn dort nicht genau der aktive
Demo-Administrator als einziger Benutzer vorhanden ist.

Das Beispielszenario heißt **LumenPay Checkout Platform** und behandelt die
fiktive Domäne digitale Zahlungen: Beträge in Cent, Checkout-Idempotenz,
Settlement am Folgetag und signierte Webhooks. Es enthält absichtlich einen
nachvollziehbaren Wissenskonflikt: Die Domain-Regel begrenzt Idempotency-Keys
auf 24 Stunden, während das LIVE-README noch 72 Stunden nennt. Vault und
Projekt erhalten verknüpfte Dokumente, aktive Branch-Snapshots, einen
offenen Befund, Änderungen, einen Doku-Lauf, einen Kontext-Zirkel, einen
Ad-hoc-Upload und einen manuell ausführbaren Agenten. Die MCP-Token-Ansicht
enthält einen ausdrücklich ungültigen Demo-Token für die reservierte,
nicht erreichbare Domain `mcp.example.test`; er stellt keine Verbindung her.
Vault und Projekt verwenden `demo-admin` als Standardverantwortlichen, sodass
die Statusansicht keine unkonfigurierten Quellen meldet.
Der private GitLab-Stub
liefert außerdem nur synthetische Projekt-, Branch-, Merge-Request- und
Vergleichsdaten für die Vorschlagsansicht; er führt keine Git-Schreiboperation
aus. Eigentümer der nutzerbezogenen Datensätze ist ausschließlich
`demo-admin@openbrain.local`.

Öffne danach `http://localhost:18083`. Unter anderem zeigen Startseite,
Vault/Graph, Projektseiten, Änderungen, Befunde, Vorschläge, Doku aus Code,
Kontext und Agenten den zusammenhängenden Beispieldatensatz. Im Code-Wiki
lassen sich z. B. `demo/knowledge-vault/wiki/lumenpay-idempotency.md` und
`demo/knowledge-vault/wiki/lumenpay-checkout.md` auflösen. Alle Inhalte,
Autorennamen und Referenzen sind synthetisch und bleiben in den eigens für
diese Demo angelegten Volumes. `OPEN_BRAIN_JOBS_ENABLED=false` hält echte
Repository-Synchronisierungen deaktiviert.

Die Screenshots zeigen eine angemeldete Code-Wiki-Referenz sowie die
konfigurierte lokale Wissensbasis. Die GitLab- und KI-Endpunkte bleiben ausschließlich
synthetische lokale Stubs; eine produktive GitLab-Repository-Synchronisierung
wird nicht simuliert.

![Angemeldeter company-brain-Admin mit aufgelöster Code-Wiki-Referenz](screenshots/ui.png)

![Konfigurierte lokale Wissensbasis](screenshots/sources.png)

## Testkonten mit Rolle USER

Zwei zusätzliche synthetische Nutzerkonten ohne Administratorrechte:

```powershell
python tools\seed_local_test_users.py
```

- `demo-autor@openbrain.local` und `demo-leser@openbrain.local`, Rolle USER.
- Das Skript lädt Einladungen über die Benutzerverwaltung des Administrators,
  aktiviert die Konten über den Einrichtungslink und prüft die Anmeldung.
- Das Passwort heißt `LOCAL_TEST_USER_PASSWORD` in der ignorierten `.env`. Fehlt
  es, erzeugt das Skript ein zufälliges Passwort und schreibt es nur dorthin.
- Das Skript ist wiederholbar; bestehende Konten erhalten einen neuen Einrichtungslink.
- Es läuft nach `tools\seed_local_demo.py`, weil dieser Seed verlangt, dass der
  Administrator der einzige Benutzer ist.

## Synthetische Testdaten

Das unabhängige Modul `data-init` erzeugt nur JSON-Metadaten zu drei
synthetischen Personas und Szenarien; es befüllt keine App-Seiten und erzeugt
keine Anmeldekonten:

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
