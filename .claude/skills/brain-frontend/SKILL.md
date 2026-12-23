---
name: brain-frontend
description: "Oberfläche von company-brain ändern – React-Feature, Route, Text, API-Typ, Design-Token."
---

# Frontend

- Neues gehört nach `frontend/src/features/<bereich>`; Gemeinsames nach `frontend/src/shared`.
- API-Typen kommen aus `npm run gen:api` (Backend muss laufen), nicht von Hand.
- Sichtbare Texte stehen in `frontend/src/shared/texts.de.ts`.
- Farben und Abstände über die vorhandenen Tokens; `frontend/src/design-tokens.test.ts` prüft sie.
- KI-Aussagen zeigen ihren Beleg und sind als Vorschlag erkennbar. Übernehmen ist eine Aktion des Menschen.
- Laden, leer, Fehler und „kein Zugriff“ sind vier eigene Zustände.

Fertig, wenn `npm run check` in `frontend/` grün ist und die Seite mit Tastatur bedienbar ist.
