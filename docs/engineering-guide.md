# company-brain: Engineering- und Dokumentationsleitfaden

## Produkt und aktueller Stand

company-brain (Open Brain) ist eine Wissensplattform mit Backend und Web-Frontend. Der Umfang, Start, Evaluation und offene Punkte sind in [README](../README.md) und [Introduction](../INTRODUCTION.md) beschrieben. Die [lokale Demo](local-demo.md) dokumentiert einen lokalen Bootstrap-Administrator sowie die Einschränkung, dass ohne autorisierte GitLab-Verbindung das Onboarding nicht bis zu einer befüllten Produktansicht fortgesetzt werden kann.

## Repository-Karte und Quellen

- [`backend/`](../backend/) und [`frontend/`](../frontend/) enthalten Server und Benutzeroberfläche.
- [`data-init/`](../data-init/) enthält lokale Initialisierungs-/Seed-Daten.
- [`docs/`](./) enthält [Drift-Evaluation](eval-drift.md), [Demo-Anleitung](local-demo.md) und die Systemübersicht.
- README/Introduction beschreiben die aktuellen Funktionen und die lokal ausführbaren Tests; diese sind für Befehle und Voraussetzungen maßgeblich.

## Entwicklungsablauf

1. Vor Änderungen Datenfluss, Rollen/Rechte und den jeweiligen Backend-/Frontend-Vertrag prüfen.
2. Dokumentation von lokalen Bootstrap- und Seed-Daten klar von produktiver Identität und importierten Wissensdaten trennen.
3. GitLab-Integration nur als verfügbar beschreiben, wenn Konfiguration, Berechtigungen und Tests dies belegen. Keine echten Tokens oder Unternehmensdaten in Fixtures/Dokumentation übernehmen.
4. Relevante Tests und Befehle gemäß README und Introduction ausführen; Evaluationsresultate sind nur mit dokumentiertem Datensatz/Verfahren reproduzierbar.
5. README, Introduction, Demo-Guide und Eval-Dokumentation gemeinsam aktualisieren, wenn sich Setup oder Verhalten ändert.

## Qualität

Für Behauptungen zu Suche, Speicherung, Integration und Berechtigungen müssen Code- und Testbelege vorhanden sein. Links prüfen, `git diff --check` ausführen und übersprungene Integrationsprüfungen ausdrücklich vermerken.

## Git-Historie und Pull Requests

Für freigegebene Historienbereinigungen gilt die lokale
[Checkliste](../.agents/skills/git-historienbereinigung/SKILL.md): Zugangsdaten zuerst
sperren oder rotieren, Referenzen und Sicherungen prüfen und GitHub-PR-Refs gesondert behandeln.
