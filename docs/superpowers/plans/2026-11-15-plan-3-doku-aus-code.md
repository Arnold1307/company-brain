# Plan 3: Doku aus Code und Änderungs-Vergleich – Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Aus einem Code-Projekt Spezifikation oder Dokumentation erzeugen, nach Code-Änderungen gezielt neu erzeugen, den Unterschied zur bisherigen Doku auf einen Blick sehen und das Ergebnis nach Freigabe ins Obsidian-Vault (MR) oder als ZIP ausgeben.

**Architecture:** Neues Modul `docgen`. Ein **Doku-Lauf** ist ein Job: Code-Dateien (nur freigeschaltete `codePaths`) lesen → Secret-Scan → je Datei-Gruppe eine KI-Zusammenfassung (Map, mit Inhalts-Hash gecacht) → je Vorlage die Doku-Dateien schreiben (Reduce) → Ergebnis speichern. Ein Folgelauf nutzt alle Zusammenfassungen weiter, deren Hash gleich blieb, und erzeugt nur betroffene Doku-Dateien neu. Ausgabe über den Port `DocTarget`; Vault-Ziel nutzt den bestehenden `VaultProposalPublisher`, erweitert um mehrere Dateien.

**Tech Stack:** Spring Boot, JobQueue, `ChatModelGateway.structured`, `GitRepositoryReader`, React, bestehendes `computeLineDiff`.

**Spec:** `docs/superpowers/specs/2026-11-15-einfacher-start-und-doku-bruecke-design.md` (§6)

**Voraussetzung:** Plan 1 (CatalogHolder, Quellen-Einstellungen). Plan 2 empfohlen (Demo-Inhalte für manuelle Prüfung).

## Global Constraints

- Code wird nur gelesen, wenn das Projekt `codePaths` nicht leer hat; Vorgabe leer. Nur diese Pfade kommen per Sparse Checkout auf die Platte.
- Vor jedem KI-Aufruf `SecretScanner.mask` über den Code; Treffer zählen in `doc_run.masked_secrets`.
- Max. 400 Dateien und 2 MB Code je Lauf; darüber bricht der Lauf mit `DOCGEN_TOO_LARGE` ab und nennt die Grenze.
- Jede erzeugte Datei hat Frontmatter `generated: true`, `source: <gitlab_path>`, `commit: <sha>`, `template: <id>`; jeder Abschnitt endet mit „Quellen: `pfad` …“.
- Nichts wird ohne `POST /api/doc-runs/{id}/publish` geschrieben; Code-Projekte werden nie beschrieben (Spec 7.6, ArchUnit bleibt).
- KI-Aufrufe zählen gegen ein eigenes Tageslimit `docgen.dailyFileLimit` (Vorgabe 2000 Dateien).
- Begriffe **Doku-Lauf**, **Doku-Vorlage**, **Doku-Ziel** vorab in `CONTEXT.md`.

## Review Focus

- Folgelauf ohne Code-Änderung → kein KI-Aufruf, Ergebnis identisch, Diff leer mit Hinweis „keine Änderungen“ (Task 3).
- Datei im Code gelöscht → zugehöriger Abschnitt entfällt, Diff zeigt ihn als entfernt (Task 3).
- Vault-Zielordner existiert schon mit handgeschriebenen Notizen gleichen Namens → Datei nicht überschreiben, sondern Konflikt anzeigen; nur Dateien mit `generated: true` dürfen ersetzt werden (Task 5).
- KI liefert ungültiges JSON für eine Gruppe → Lauf läuft weiter, Gruppe als Fehler markiert, Ergebnis enthält Hinweis (Task 2).
- Nutzer ohne Leserecht am Projekt ruft Lauf-ID direkt auf → 404 (Task 4).

---

## Dateistruktur

```
backend/src/main/java/dev/openbrain/docgen/
  package-info.java
  DocTemplate.java                 enum SPEC, TECH_DOCS, CHANGE_EXPLAINER
  DocRunId.java, DocRun.java, DocFile.java, DocDiff.java
  application/StartDocRun.java     legt Lauf an, reiht Job ein
  application/RunDocGeneration.java JobHandler "docgen"
  application/DiffDocRuns.java
  application/PublishDocRun.java
  application/port/DocRunStore.java, CodeReader.java, DocTarget.java
  adapter/out/JdbcDocRunStore.java
  adapter/out/GitCodeReader.java   nutzt GitRepositoryReader, Sparse auf codePaths
  adapter/out/VaultDocTarget.java
  adapter/out/ZipDocTarget.java
  adapter/in/DocRunController.java
backend/src/main/resources/prompts/docgen-summarize.st, docgen-spec.st, docgen-tech.st, docgen-change.st
backend/src/main/resources/db/migration/V20__doc_run.sql
frontend/src/features/docgen/DocGenPage.tsx, DocRunView.tsx, DocDiffView.tsx, *.test.tsx
```

---

### Task 1: Code lesen, wenn freigeschaltet

**Files:**
- Modify: `catalog/ProjectSource.java` (+ `List<String> codePaths`), `catalog/application/BuildCatalog.java` (Default `List.of()`), `catalog/application/SaveSources.java` + Quellen-UI „Erweitert“ (Feld „Code-Pfade für Doku“, z. B. `src/main/**`)
- Modify: `ingestion/adapter/out/GitCliReader.java` (Sparse-Muster = docs ∪ codePaths)
- Create: `docgen/application/port/CodeReader.java`, `docgen/adapter/out/GitCodeReader.java`
- Test: `docgen/GitCodeReaderTest.java` (lokales Repo in `@TempDir`), Ergänzung in bestehendem GitCliReader-Test: ohne `codePaths` landet keine `.java`-Datei im Klon.

**Interfaces:**
- Produces:
  - `record CodeFile(String path, String content, String contentHash)`
  - `interface CodeReader { CodeSnapshot read(SourceId project, RefKind ref); }` mit `record CodeSnapshot(CommitSha commit, List<CodeFile> files)`; wirft `DocGenException(DOCGEN_CODE_DISABLED)` bei leeren `codePaths`, `DOCGEN_TOO_LARGE` bei > 400 Dateien oder > 2 MB; Binärdateien (NUL-Byte in den ersten 8 KB) werden übersprungen.

- [ ] **Step 1:** Tests: leere `codePaths` → `DOCGEN_CODE_DISABLED`; `codePaths=["src/**"]` → nur Dateien unter `src/`; 401 Dateien → `DOCGEN_TOO_LARGE`; PNG übersprungen.
- [ ] **Step 2–4:** FAIL → umsetzen → PASS.
- [ ] **Step 5:** Commit `feat(docgen): read code paths when enabled per project`.

---

### Task 2: Doku-Lauf erzeugen

**Files:**
- Create: `docgen/DocTemplate.java`, `DocRunId.java`, `DocRun.java`, `DocFile.java`, `application/StartDocRun.java`, `application/RunDocGeneration.java`, `application/port/DocRunStore.java`, `adapter/out/JdbcDocRunStore.java`, Prompts, `V20__doc_run.sql`
- Test: `docgen/RunDocGenerationTest.java` (Fake `ChatModelGateway`, Fake `CodeReader`), `docgen/JdbcDocRunStoreIT.java`

**Interfaces:**
- Consumes: `CodeReader`, `ChatModelGateway.structured`, `SecretScanner`, `JobQueue.enqueue`, `AccessScope`.
- Produces:
  - Tabellen: `doc_run(id, source_id, template, target_kind, target_folder, commit, base_run_id null, status QUEUED|RUNNING|DONE|FAILED, error, masked_secrets, created_by, created_at, finished_at)`, `doc_run_file(run_id, path, content, content_hash, source_paths text[])`, `doc_summary(content_hash primary key, model, summary jsonb, created_at)`.
  - `record DocFile(String path, String content, List<String> sourcePaths)`
  - `StartDocRun.start(AccessScope scope, CurrentUser user, SourceId project, DocTemplate template, String targetFolder) -> DocRunId` – prüft `scope.canRead(project)`; `base_run_id` = letzter `DONE`-Lauf gleicher Quelle+Vorlage.
  - `RunDocGeneration.handle(DocRunId)`: Gruppen = Dateien je Verzeichnis bis 40 KB; Zusammenfassung je Gruppe über `doc_summary` (Hash = sha256 der sortierten Datei-Hashes + Modellname) gecacht; Reduce je Vorlage: Prompt bekommt alle Zusammenfassungen und liefert `List<DocFile>` als JSON. `SPEC` → `spezifikation/<modul>.md` je Top-Level-Verzeichnis + `spezifikation/index.md`; `TECH_DOCS` → `technik/<modul>.md` + `technik/index.md`; `CHANGE_EXPLAINER` → eine Datei `aenderungen/<datum>.md` aus dem Code-Diff seit `base_run_id`.
  - Obsidian-Ausgabe: Links zwischen erzeugten Dateien als `[[datei]]`.

- [ ] **Step 1: Failing tests**

```java
@Test void producesFilesWithFrontmatterAndSources() {
    DocRun run = generate(SPEC, files("src/order/Order.java", "src/billing/Invoice.java"));
    assertThat(run.files()).extracting(DocFile::path).contains("spezifikation/index.md", "spezifikation/order.md");
    assertThat(run.file("spezifikation/order.md").content()).startsWith("---\ngenerated: true\nsource: demo/shop-backend\n").contains("Quellen: `src/order/Order.java`");
}
@Test void secretsMaskedBeforeAi() { generate(SPEC, file("src/a.java", "token=glpat-abcdefghij1234567890")); assertThat(ai.prompts()).noneMatch(p -> p.contains("glpat-")); }
@Test void invalidAiOutputForOneGroupDoesNotFailRun() { /* Fake wirft AiInvalidOutputException für Gruppe 2 → status DONE, index.md nennt "nicht dokumentiert: src/billing" */ }
@Test void userWithoutAccessCannotStart() { assertThatThrownBy(() -> start(scopeWithout(project))).isInstanceOf(NotFound.class); }
```

- [ ] **Step 2–4:** FAIL → umsetzen → PASS.
- [ ] **Step 5:** Commit `feat(docgen): generate spec and docs from code`.

---

### Task 3: Änderungen holen und Unterschied

**Files:**
- Create: `docgen/DocDiff.java`, `application/DiffDocRuns.java`, `application/RefreshAndRegenerate.java`
- Test: `docgen/DiffDocRunsTest.java`, `docgen/IncrementalRunTest.java`

**Interfaces:**
- Consumes: `SyncSource`/`JobQueue` (Sync einreihen), `StartDocRun`, `DocRunStore`.
- Produces:
  - `record DocDiff(DocRunId base, DocRunId head, CommitSha baseCommit, CommitSha headCommit, List<String> codeCommits, List<FileChange> files)` mit `record FileChange(String path, ChangeKind kind, String before, String after)` und `enum ChangeKind { ADDED, CHANGED, REMOVED, UNCHANGED }`.
  - `DiffDocRuns.diff(AccessScope, DocRunId head) -> DocDiff` – gegen `base_run_id`; ohne Basis: alle `ADDED`. `codeCommits` = `git log --format=%h %s base..head -- <codePaths>` (max. 50).
  - `RefreshAndRegenerate.run(AccessScope, CurrentUser, SourceId, DocTemplate) -> DocRunId` – reiht Sync für die Quelle ein, danach (Job-Kette über `notBefore` oder Folge-Job nach Sync-Erfolg) einen Doku-Lauf.
  - Inkrementell: Gruppen mit unverändertem Hash nehmen die gecachte Zusammenfassung; ist **keine** Gruppe geändert, wird das Reduce übersprungen und die Dateien des Basislaufs übernommen.

- [ ] **Step 1:** Tests: Folgelauf ohne Änderung → `ai.calls() == 0`, alle `UNCHANGED`; eine Datei geändert → genau ein Summarize-Aufruf + ein Reduce; Datei gelöscht → Abschnitt fehlt, `REMOVED`/`CHANGED`; `codeCommits` enthält die Commit-Betreffzeilen.
- [ ] **Step 2–4:** FAIL → umsetzen → PASS.
- [ ] **Step 5:** Commit `feat(docgen): incremental regeneration and doc diff`.

---

### Task 4: API

**Files:**
- Create: `docgen/adapter/in/DocRunController.java`
- Test: `docgen/DocRunControllerIT.java`

**Interfaces:**
- Produces:
  - `POST /api/doc-runs {source, template, targetFolder}` → 202 `{id}`
  - `POST /api/doc-runs/refresh {source, template}` → 202 `{id}`
  - `GET /api/doc-runs?source=` → Liste `{id, template, status, commit, createdAt, createdBy}`
  - `GET /api/doc-runs/{id}` → Lauf + Dateien
  - `GET /api/doc-runs/{id}/diff` → `DocDiff`
  - `GET /api/doc-runs/{id}/export.zip` → ZIP (Task 5)
  - `POST /api/doc-runs/{id}/publish {target: "VAULT"|"WIKI", connection?}` (Task 5 / Plan 4)
  - Fehlercodes: `DOCGEN_CODE_DISABLED` (422), `DOCGEN_TOO_LARGE` (422), `DOCGEN_LIMIT_REACHED` (429); fremde Läufe → 404.

- [ ] **Step 1:** IT: Nutzer A startet, Nutzer B ohne Recht am Projekt → `GET /api/doc-runs/{id}` 404; Nutzer mit Recht → 200. Projekt ohne `codePaths` → 422 `DOCGEN_CODE_DISABLED`.
- [ ] **Step 2–4:** FAIL → umsetzen → PASS; `npm run gen:api` erneuert `schema.ts`.
- [ ] **Step 5:** Commit `feat(docgen): doc run api`.

---

### Task 5: Ausgabe ins Vault und als ZIP

**Files:**
- Create: `docgen/application/port/DocTarget.java`, `adapter/out/VaultDocTarget.java`, `adapter/out/ZipDocTarget.java`, `application/PublishDocRun.java`
- Modify: `proposals/ProposalCommit.java` + `proposals/adapter/out/GitVaultProposalPublisher.java` – mehrere Dateien in einem Commit (`List<FileChange> files` statt `path`/`newContent`; Einzeldatei-Konstruktor bleibt); Pfadprüfungen gelten für jede Datei.
- Test: `docgen/VaultDocTargetTest.java`, bestehende Publisher-ITs erweitert um Mehrdatei-Fall

**Interfaces:**
- Produces:
  - `interface DocTarget { String kind(); PublishOutcome publish(DocRun run, CurrentUser user, Map<String,String> options); }` mit `sealed interface PublishOutcome permits MergeRequest, Download, External, Conflicts` – `record Conflicts(List<String> paths)` für handgeschriebene Dateien im Ziel.
  - `VaultDocTarget`: Ordner = `targetFolder` (Vorgabe `generiert/<projekt>/`), Branch `doku/<projekt>-<lauf-id>`, MR-Titel „Doku aus <Projekt> @ <sha7>“; liest vorhandene Zieldateien, ersetzt nur solche mit Frontmatter `generated: true`, sonst `Conflicts`.
  - `ZipDocTarget`: Dateien + `README.md` mit Lauf-Metadaten.

- [ ] **Step 1:** Tests: Zielordner enthält `order.md` ohne `generated` → `Conflicts(["…/order.md"])`, kein Push; nur generierte Dateien → ein Commit mit allen Dateien, Branch-Name wie oben; ZIP enthält alle Pfade.
- [ ] **Step 2–4:** FAIL → umsetzen → PASS; `ArchitectureTest` grün (Schreibweg weiterhin nur `GitVaultProposalPublisher`).
- [ ] **Step 5:** Commit `feat(docgen): publish to vault as merge request or download zip`.

---

### Task 6: Oberfläche „Doku“

**Files:**
- Create: `frontend/src/features/docgen/DocGenPage.tsx`, `DocRunView.tsx`, `DocDiffView.tsx`, Tests
- Modify: `router.tsx` (`/doku`, `/doku/:runId`), `AppShell.tsx` (Navigation „Doku“), Projektseite (Reiter „Doku erzeugen“), `texts.de.ts`, `client.ts`

**Interfaces:**
- Consumes: API aus Task 4, `computeLineDiff` aus `features/proposals/diff.ts` (nach `shared/diff.ts` verschieben, Import in `proposals` anpassen).
- Ansicht:

```
Doku · Shop Backend                       [Änderungen holen & neu erzeugen]
Vorlage (Spezifikation ▾)  Ziel (Obsidian-Vault ▾)  Ordner [generiert/shop-backend/]
────────────────────────────────────────────────────────────────────────────
Seit letztem Lauf: 3 Code-Commits · 2 geändert · 1 neu · 0 entfallen
 a1b2c3d Rechnungskauf bis 1000 €   …
────────────────────────────────────────────────────────────────────────────
▸ spezifikation/checkout.md   geändert   | alt            | neu             |
▸ spezifikation/index.md      geändert
▸ spezifikation/export.md     neu
────────────────────────────────────────────────────────────────────────────
                                     [Als ZIP]  [Ins Vault vorschlagen]
```

- [ ] **Step 1:** Tests: Zusammenfassungszeile aus Fake-`DocDiff`; Klick auf Datei zeigt zweispaltigen Diff; Projekt ohne `codePaths` → Hinweis mit Link „Code-Pfade unter Quellen freischalten“ (nur Admin) statt Button; `Conflicts` → Liste der Pfade und kein Erfolgshinweis; Status `RUNNING` pollt alle 2 s bis `DONE`.
- [ ] **Step 2–4:** FAIL → umsetzen → PASS; `npm run check`.
- [ ] **Step 5:** Manuell im Demo-Profil: `demo/shop-backend` mit `codePaths=["src/**"]` (Demo-Repo um `src/` ergänzen, Plan 2 Task 1), Lauf, Änderung per neuem Demo-Commit, Folgelauf, Diff prüfen.
- [ ] **Step 6:** Commit `feat(docgen): doc generation and diff ui`.
