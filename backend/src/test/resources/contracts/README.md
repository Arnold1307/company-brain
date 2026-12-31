# Vertragskopien für den Schematest

Kopien aus `sdlc-contracts` **Tag `v2.2.0`** (Commit `2fb1041`), nur für `WikiUpdatedEventContractTest`.
Nicht von Hand ändern. Bei einer neuen Vertragsversion beide Dateien aus dem neuen Tag ersetzen:
`git -C sdlc-contracts show <tag>:schemas/sdlc-event-v1.schema.json` und
`git -C sdlc-contracts show <tag>:schemas/payloads/wiki-updated.payload.schema.json`.
