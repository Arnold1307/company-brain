---
name: brain-backend-modul
description: "Backend von company-brain ändern – Modul, Endpunkt, Port, Adapter, Zugriff auf Projekte, Flyway-Migration, ArchitectureTest rot."
---

# Backend-Modul

1. Begriff in `CONTEXT.md` suchen; ein neuer Fachbegriff kommt zuerst dort hinein.
2. Aufbau je Modul: `domain` ohne Framework, `application` mit Ports, `adapter/in` und `adapter/out`. Controller sprechen mit der Anwendungsschicht.
3. Zugriff: Der Controller nimmt `AccessScope` als Parameter ohne Annotation und reicht ihn weiter. Gefiltert wird **im SQL**, damit Anzahl und Seitenzahlen nichts verraten.
4. Zugangstokens im Klartext bleiben in `identity` und `proposals`. In den Vault schreibt nur `GitVaultProposalPublisher`.
5. Migration: nächste freie Nummer unter `backend/src/main/resources/db/migration/`, bestehende Dateien bleiben unverändert.
6. API geändert: bei laufendem Backend im Frontend `npm run gen:api`.

Ist `ArchitectureTest` rot, ist der Code am falschen Ort. Die Regel ändert nur eine bewusste Architekturentscheidung.

Fertig, wenn `./mvnw verify` in `backend/` mit laufendem Docker grün ist. Ohne Docker überspringt `PostgresTestBase` die Datenbanktests; dann ist nichts bewiesen.
