# Sicherheit

## Sicherheitslücke melden

Bitte melde Sicherheitslücken nicht öffentlich als Issue. Nutze stattdessen die private Meldung über GitHub: Reiter **Security** → **Report a vulnerability**. Wir prüfen die Meldung und antworten so schnell wie möglich.

## Was du melden solltest

- Umgehung von Anmeldung, Rollen oder Zugriffsschutz
- Zugriff auf fremde Projekte oder Daten
- Injection (SQL, Script, Header), SSRF oder CSRF-Umgehung
- Offengelegte Geheimnisse, API-Schlüssel oder Standard-Zugangsdaten

## Betrieb

- Im Live-Betrieb nur hinter HTTPS betreiben.
- Keine echten Zugangsdaten, API-Schlüssel oder .env-Dateien ins Repository committen.
- Standard- oder Demo-Passwörter im Produktivbetrieb nicht verwenden und Secrets regelmäßig rotieren.
