# company-brain: lokale Demo und Testkonto

Architektur, Dokumentationsquellen und Änderungsregeln: [Engineering-Leitfaden](engineering-guide.md).

Der lokale Erststart legt kein gemeinsames Standardpasswort an. Beim
Bootstrap-Setup kann ein isoliertes Testkonto, zum Beispiel
`demo-admin@openbrain.local`, erstellt werden; das Passwort wird bei der
Einrichtung lokal festgelegt.

Geschuetzte Produktbereiche setzen eine abgeschlossene Einrichtung, eine
echte autorisierte GitLab-Verbindung und einen dedizierten, synthetischen
Test-Vault voraus. Keine fremden Tokens oder vertraulichen Projektinhalte
verwenden. Der offline Drift-Eval-Korpus enthaelt 40 synthetische Faelle und
laeuft mit `./mvnw verify -Peval` aus `backend/`; dieser Eval-Lauf ist kein
Live-GitLab- oder Live-Modelltest.

![Angemeldete company-brain-Onboarding-Seite im lokalen Testsetup](screenshots/ui.png)

Die Aufnahme zeigt den angemeldeten Bootstrap-Admin im Onboarding. Fuer diese
lokale Instanz war kein GitLab-Nutzerzugang konfiguriert; deshalb ist kein
Produktdashboard abgebildet. Es wurde keine Login-Seite aufgenommen.

Der isolierte Screenshot-Stack ist inzwischen gestoppt; das Datenbank-Volume
mit dem lokalen Testkonto bleibt erhalten. `docker compose down -v` wuerde es
loeschen.
