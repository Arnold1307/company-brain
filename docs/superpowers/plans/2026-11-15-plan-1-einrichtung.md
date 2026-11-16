# Plan 1: Grundlagen und Einrichtung – Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Open Brain startet ohne YAML und ohne Geheimnisse, führt im Browser durch die Einrichtung (Admin, GitLab-PAT, Quellen aus der Projektliste, KI) und übernimmt die Werte ohne Neustart.

**Architecture:** Einstellungen liegen in der Tabelle `app_setting` (Geheimnisse mit `TokenCipher` verschlüsselt), Umgebungsvariablen überschreiben sie. Ein `CatalogHolder` liefert den aktuellen `Catalog` und baut ihn bei Änderung neu; alle bisherigen Konsumenten von `Catalog` bekommen stattdessen `CatalogHolder` und lesen `current()` pro Aufruf. KI- und GitLab-Gateways werden per `Supplier` lazy aus dem aktuellen Stand gebaut. Ein `SetupGuard`-Filter sperrt die API, solange die Einrichtung fehlt.

**Tech Stack:** Java 25, Spring Boot 4.1.2, Spring Security, JDBC, Flyway, PostgreSQL/Testcontainers, React 19, TanStack Query, Vitest.

**Spec:** `docs/superpowers/specs/2026-11-15-einfacher-start-und-doku-bruecke-design.md` (§3, §4, §8)

## Global Constraints

- Variablennamen exakt: `GITLAB_URL`, `GITLAB_PAT`, `GITLAB_WEBHOOK_SECRET`, `AI_BASE_URL`, `AI_API_KEY`, `AI_CHAT_MODEL`, `AI_EMBEDDING_MODEL`, `PUBLIC_URL`, `ENCRYPTION_KEY`, `DB_PASSWORD`.
- Alte Namen `OPEN_BRAIN_*` werden als Fallback gelesen und je Treffer einmal mit `WARN` „veraltet, bitte <neuer Name>“ geloggt.
- Kein Geheimnis in Log, Exception-Text, API-Antwort oder `toString()`; API liefert für Geheimnisse nur `{"set": true|false, "source": "ENV"|"DB"|null}`.
- Einrichtungscode: 8 Zeichen aus `[A-HJ-NP-Z2-9]`, nur auf stdout, in konstanter Zeit geprüft, max. 10 Fehlversuche je 15 min und IP.
- Neue Fehlercodes: `SETUP_REQUIRED` (503), `SETUP_CODE_INVALID` (403), `SETUP_DONE` (409).
- Neue Domänenbegriffe zuerst in `CONTEXT.md`: **Einstellung**, **Einrichtung**.
- Bestehende Tests müssen grün bleiben; `./mvnw verify` und `npm run check` am Ende jedes Tasks.

## Review Focus

- PAT ohne `read_repository` oder abgelaufen → Einrichtung zeigt die konkrete Meldung, speichert nichts (Task 6).
- Projektliste mit > 100 Projekten → Paging über alle Seiten, Suche serverseitig (Task 6).
- KI-Anbieter ohne `/models` → Freitextfeld statt Fehler (Task 7).
- Einstellung in Umgebung **und** DB unterschiedlich → Umgebung gewinnt, UI zeigt gesperrt (Task 3).
- Zwei Browser durchlaufen gleichzeitig Schritt 1 → nur ein Admin entsteht, der zweite bekommt `SETUP_DONE` (Task 5).

---

## Dateistruktur

```
backend/src/main/java/dev/openbrain/
  platform/web/SpaFallbackConfig.java          (neu)  SPA-Routen → index.html
  settings/                                     (neues Modul)
    Setting.java                                enum aller Einstellungen mit Env-Namen, Alt-Namen, secret-Flag
    Settings.java                               Lesesicht: value(Setting), source(Setting)
    application/SettingsService.java            lesen (Env > DB), schreiben, Änderungs-Event
    application/port/SettingsStore.java
    adapter/out/JdbcSettingsStore.java
    adapter/in/SettingsController.java          /api/admin/settings
    SettingsChanged.java                        Event
    EncryptionKeyProvider.java                  ENCRYPTION_KEY oder <data>/encryption.key
  catalog/CatalogHolder.java                    (neu)  current(), rebuild bei SettingsChanged
  catalog/application/BuildCatalog.java         (neu)  Catalog aus Settings + source-Tabelle
  setup/                                        (neues Modul)
    SetupState.java                             required(), missing()
    SetupCode.java
    adapter/in/SetupController.java             /api/setup/**
    adapter/in/SetupGuardFilter.java
    application/CompleteSetup.java
    application/ListGitLabProjects.java
    application/ProbeAi.java
backend/src/main/resources/db/migration/V19__app_setting.sql
frontend/src/features/setup/SetupPage.tsx, steps/*.tsx, *.test.tsx
frontend/src/features/settings/SettingsPage.tsx, SourcesPage.tsx
```

---

### Task 1: Bekannte Startfehler beheben

**Files:**
- Create: `backend/src/main/java/dev/openbrain/platform/web/SpaFallbackConfig.java`
- Test: `backend/src/test/java/dev/openbrain/platform/web/SpaFallbackTest.java` (liegt schon im Arbeitsbaum, ungetestet), `backend/src/test/resources/static/index.html`
- Modify: `frontend/src/router.tsx:24`, `frontend/src/features/auth/LoginPage.test.tsx:20,57`, `frontend/src/features/admin/UsersPage.test.tsx:44`
- Commit dazu: die schon vorhandenen Änderungen an `Dockerfile`, `docker-compose.yml`, `.env.example`, `.gitignore`, `README.md`, `frontend/package.json`, `frontend/package-lock.json`

**Interfaces:**
- Produces: `@Configuration class SpaFallbackConfig implements WebMvcConfigurer` – Pfade ohne Punkt im letzten Segment und nicht unter `/api`, `/mcp`, `/hooks`, `/actuator`, `/v3`, `/swagger-ui` liefern `classpath:/static/index.html`.

- [x] **Step 1:** `SpaFallbackTest` ausführen: `./mvnw -q test -Dtest=SpaFallbackTest` → FAIL (`SpaFallbackConfig` fehlt). Hinweis: Maven braucht Netz; bei „Host unbekannt“ erst Proxy/Netz klären, nicht umgehen.
- [x] **Step 2:** `SpaFallbackConfig` per `addResourceHandlers("/**")` mit eigenem `PathResourceResolver` umsetzen: existierende Datei ausliefern, sonst bei passendem Pfad `index.html`, sonst `null`.
- [x] **Step 3:** Test erneut → PASS. Zusätzlich `SignInIT`, `UserAdminIT` grün.
- [x] **Step 4:** Frontend-Route `/activate` → `/konto-einrichten` umbenennen (Pfad aus `OneTimeLinks.PATH`), Tests anpassen; `/activate` als `<Navigate>` auf `/konto-einrichten` mit Query behalten.
- [x] **Step 5:** Frontend-Test ergänzen in `LoginPage.test.tsx`:

```tsx
it('renders the activation form under /konto-einrichten', () => {
  renderLogin('/konto-einrichten?token=abc')
  expect(screen.getByRole('heading', { name: 'Konto einrichten' })).toBeInTheDocument()
})
```

- [x] **Step 6:** `npm run check` und `./mvnw verify` → grün.
- [x] **Step 7:** Commit `fix: serve SPA routes, align one-time link route, make docker compose start`.

---

### Task 2: Einstellungen speichern

**Files:**
- Create: `settings/Setting.java`, `settings/Settings.java`, `settings/SettingsChanged.java`, `settings/application/SettingsService.java`, `settings/application/port/SettingsStore.java`, `settings/adapter/out/JdbcSettingsStore.java`, `settings/EncryptionKeyProvider.java`, `settings/package-info.java` (`@ApplicationModule`)
- Create: `backend/src/main/resources/db/migration/V19__app_setting.sql`
- Modify: `platform/TokenCipher.java` (zusätzliche Fabrik `fromKey(String id, byte[] key)`), `identity/IdentityConfig.java:126-130` (Cipher aus `EncryptionKeyProvider`)
- Test: `settings/SettingsServiceTest.java` (Unit, Fake-Store), `settings/JdbcSettingsStoreIT.java`, `settings/EncryptionKeyProviderTest.java`

**Interfaces:**
- Produces:
  - `enum Setting { GITLAB_URL, GITLAB_PAT, GITLAB_WEBHOOK_SECRET, AI_BASE_URL, AI_API_KEY, AI_CHAT_MODEL, AI_EMBEDDING_MODEL, AI_EMBEDDING_DIMENSIONS, PUBLIC_URL; String envName(); List<String> legacyEnvNames(); boolean secret(); boolean requiredForSetup(); Optional<String> defaultValue(); }` – Alt-Namen: `OPEN_BRAIN_GITLAB_SERVICE_TOKEN`→`GITLAB_PAT`, `OPEN_BRAIN_WEBHOOK_SECRET`→`GITLAB_WEBHOOK_SECRET`, `OPEN_BRAIN_AI_KEY`→`AI_API_KEY`, `OPEN_BRAIN_PUBLIC_URL`→`PUBLIC_URL`. Vorgabe `GITLAB_URL`=`https://gitlab.com`. `AI_EMBEDDING_DIMENSIONS` ist nicht per Env gedacht, wird von `ProbeAi` gesetzt.
  - `enum SettingSource { ENV, DB, DEFAULT }`
  - `interface Settings { Optional<String> value(Setting s); Optional<SettingSource> source(Setting s); Set<Setting> missingForSetup(); }`
  - `class SettingsService implements Settings { void save(Map<Setting,String> values); }` – wirft `IllegalArgumentException`, wenn ein per ENV gesetzter Wert überschrieben werden soll; veröffentlicht danach `SettingsChanged(Set<Setting> changed)` über `ApplicationEventPublisher`.
  - `interface SettingsStore { Map<Setting,String> loadAll(); void upsert(Setting s, String plainValue); }` – Adapter verschlüsselt `secret()`-Werte.
  - `class EncryptionKeyProvider { TokenCipher cipher(); }` – Reihenfolge: `ENCRYPTION_KEY` (Base64, 32 Byte) → `OPEN_BRAIN_TOKEN_KEYS` (bestehendes Format) → Datei `<data-dir>/encryption.key` (wird mit `SecureRandom` erzeugt, Rechte `rw-------` wo möglich).

- [x] **Step 1: Failing tests**

```java
@Test void envWinsOverDb() {
    store.upsert(Setting.AI_BASE_URL, "https://db.example");
    var s = service(Map.of("AI_BASE_URL", "https://env.example"));
    assertThat(s.value(Setting.AI_BASE_URL)).contains("https://env.example");
    assertThat(s.source(Setting.AI_BASE_URL)).contains(SettingSource.ENV);
}
@Test void legacyNameIsReadAndWarned() {
    var s = service(Map.of("OPEN_BRAIN_AI_KEY", "k"));
    assertThat(s.value(Setting.AI_API_KEY)).contains("k");
    assertThat(logs).anyMatch(l -> l.contains("OPEN_BRAIN_AI_KEY") && l.contains("AI_API_KEY") && !l.contains("=k"));
}
@Test void cannotOverwriteEnvValue() {
    var s = service(Map.of("GITLAB_URL", "https://g"));
    assertThatThrownBy(() -> s.save(Map.of(Setting.GITLAB_URL, "x"))).isInstanceOf(IllegalArgumentException.class);
}
@Test void missingForSetupListsRequiredWithoutValue() {
    assertThat(service(Map.of()).missingForSetup()).containsExactlyInAnyOrder(
        Setting.GITLAB_PAT, Setting.AI_BASE_URL, Setting.AI_API_KEY, Setting.AI_CHAT_MODEL, Setting.AI_EMBEDDING_MODEL);
}
@Test void saveFiresChangedEvent() { /* save AI_CHAT_MODEL → event.changed() == {AI_CHAT_MODEL} */ }
```

`JdbcSettingsStoreIT`: nach `upsert(GITLAB_PAT, "glpat-x")` enthält `select value from app_setting where key='GITLAB_PAT'` nicht `glpat-x`, `loadAll()` liefert `glpat-x`.
`EncryptionKeyProviderTest`: ohne Env wird Datei erzeugt; zweiter Aufruf mit gleicher Datei entschlüsselt, was der erste verschlüsselt hat.

- [x] **Step 2:** Tests ausführen → FAIL.
- [x] **Step 3:** Migration `V19__app_setting.sql`: `create table app_setting (key text primary key, value text not null, encrypted boolean not null, updated_at timestamptz not null default now());`
- [x] **Step 4:** Klassen umsetzen; `TokenCipher.fromEnvironment` bleibt für Bestandscode.
- [x] **Step 5:** Tests → PASS; `ArchitectureTest` grün (neues Modul in Modulith-Regeln eintragen, falls dort gelistet).
- [x] **Step 6:** Commit `feat(settings): store settings in db with env override`.

---

### Task 3: Katalog aus Einstellungen, ohne Neustart

**Files:**
- Create: `catalog/CatalogHolder.java`, `catalog/application/BuildCatalog.java`
- Modify: `catalog/CatalogConfig.java` (Bean `CatalogHolder` statt `Catalog`; optionaler YAML-Import aus `OPEN_BRAIN_CONFIG` beim ersten Start: Quellen in `source`, Werte in `app_setting`, nur wenn `app_setting` leer)
- Modify: alle 29 Konsumenten von `Catalog` (Liste: `grep -rln "Catalog catalog" backend/src/main/java`) → Konstruktor nimmt `CatalogHolder`, jeder Aufruf `holder.current()`; `AiGatewayConfig` liefert Gateways, die pro Aufruf den Client aus `current().ai()` holen und bei geändertem `AiSettings` neu bauen.
- Modify: `catalog/adapter/out/JdbcSourceRegistry.java` (`List<StoredSource> listActive()`), `source.config` speichert Projekteinstellungen
- Test: `catalog/BuildCatalogTest.java`, `catalog/CatalogHolderIT.java`, bestehende Tests auf `CatalogHolder` umstellen (Hilfsmethode `CatalogHolder.fixed(Catalog)` nur im Testpaket `testsupport`)

**Interfaces:**
- Consumes: `Settings`, `SettingsChanged` (Task 2), `SourceRegistry`.
- Produces:
  - `public final class CatalogHolder { public Optional<Catalog> current(); public Catalog require(); }` – `require()` wirft `SetupRequiredException` (neu in `catalog`), wenn Einstellungen oder Wissensbasis fehlen.
  - `public final class BuildCatalog { Optional<Catalog> build(Settings s, List<StoredSource> sources); }` – leer, wenn `missingForSetup()` nicht leer oder kein aktives VAULT.
  - `record StoredSource(SourceId id, SourceKind kind, String gitlabPath, String displayName, Map<String,Object> config)`
  - `CatalogChanged(Catalog catalog)` Event nach jedem Neuaufbau; `IngestionConfig.ReconcileTriggers` hört darauf und reiht für neue Quellen einen Sync ein.

- [x] **Step 1: Failing tests**

```java
@Test void emptyWithoutVault()          { assertThat(build(fullSettings(), List.of(project("a/b")))).isEmpty(); }
@Test void emptyWhenAiKeyMissing()      { assertThat(build(settingsWithout(AI_API_KEY), List.of(vault("w/v")))).isEmpty(); }
@Test void projectDefaultsApplied() {
    Catalog c = build(fullSettings(), List.of(vault("w/v"), project("a/b", Map.of("liveBranch", "prod")))).orElseThrow();
    ProjectSource p = c.projects().getFirst();
    assertThat(p.developBranch()).isEqualTo("main");
    assertThat(p.docs()).containsExactly("docs/**/*.md");
    assertThat(p.changelog()).isEqualTo("CHANGELOG.md");
}
```

`CatalogHolderIT`: nach `settings.save(AI_CHAT_MODEL → "m2")` liefert `holder.require().ai().chatModel()` `"m2"`, ohne Kontext-Neustart. Mit leerer DB ist `current()` leer und der Kontext startet trotzdem.

- [x] **Step 2:** Tests → FAIL.
- [x] **Step 3:** `BuildCatalog`, `CatalogHolder` (hält `AtomicReference<Optional<Catalog>>`, baut bei `ApplicationReadyEvent` und `SettingsChanged` neu) umsetzen.
- [x] **Step 4:** Konsumenten umstellen, Modul für Modul; nach jedem Modul `./mvnw -q test -pl . -Dtest='dev.openbrain.<modul>.**'`.
- [x] **Step 5:** `./mvnw verify` → grün; App startet mit leerer DB (`docker compose up` ohne `.env`-Geheimnisse) und `/actuator/health` = UP.
- [x] **Step 6:** `docker-compose.yml` auf neue Namen umstellen (`${GITLAB_PAT:-}` usw., keine `:?`-Pflicht mehr, kein YAML-Mount), `.env.example` neu schreiben (nur Tabelle §3 mit Kommentaren), README-Startabschnitt kürzen auf `docker compose up -d --build` + „Browser öffnen, Code aus `docker compose logs app` eingeben“.
- [x] **Step 7:** Commit `feat(catalog): build catalog from settings at runtime`.

---

### Task 4: Einrichtungssperre und Code

**Files:**
- Create: `setup/SetupState.java`, `setup/SetupCode.java`, `setup/adapter/in/SetupGuardFilter.java`, `setup/package-info.java`
- Modify: `platform/web/SecurityConfig.java` (`/api/setup/**` permitAll; Filter vor Spring Security einhängen)
- Test: `setup/SetupGuardIT.java`, `setup/SetupCodeTest.java`

**Interfaces:**
- Consumes: `Settings.missingForSetup()`, `AccountRepository` (gibt es einen Admin?), `CatalogHolder.current()`.
- Produces:
  - `public class SetupState { boolean required(); SetupStatus status(); }` mit `record SetupStatus(boolean adminExists, Set<Setting> missing, boolean vaultChosen, Map<Setting, SettingSource> sources)`
  - `public class SetupCode { String current(); boolean matches(String candidate, String clientIp); void invalidate(); }` – erzeugt beim Start, wenn `required()`, und schreibt `System.out.println("Einrichtungscode: XXXX-XXXX – öffne <PUBLIC_URL oder http://localhost:8080>/einrichtung")`.
  - Filter: wenn `required()` und Pfad beginnt mit `/api/` aber nicht `/api/setup/` → 503 Problem `SETUP_REQUIRED`. `/hooks/gitlab` → 503 ohne Body.

- [x] **Step 1: Failing tests**

```java
@Test void apiBlockedUntilSetup()  { assertThat(get("/api/me").status()).isEqualTo(503); assertThat(get("/api/me").json("code")).isEqualTo("SETUP_REQUIRED"); }
@Test void setupStatusOpen()       { assertThat(get("/api/setup").status()).isEqualTo(200); }
@Test void healthOpen()            { assertThat(get("/actuator/health").status()).isEqualTo(200); }
@Test void spaStillServed()        { assertThat(get("/einrichtung").status()).isEqualTo(200); }
@Test void codeLockoutAfterTenFailures() { /* 10× falsch → 11. Versuch mit richtigem Code = 429 */ }
```

- [x] **Step 2:** → FAIL. **Step 3:** umsetzen. **Step 4:** → PASS, bestehende ITs grün (ITs legen in `PostgresTestBase` vollständige Einstellungen + Admin an).
- [x] **Step 5:** Commit `feat(setup): block api until setup is complete`.

---

### Task 5: Einrichtung Schritt 1 – erster Admin

**Files:**
- Create: `setup/adapter/in/SetupController.java`, `setup/application/CompleteSetup.java`
- Test: `setup/SetupAdminIT.java`

**Interfaces:**
- Consumes: `InviteUser` / Passwort-Setzen aus `identity` (bestehend; ggf. neue Methode `CreateFirstAdmin.create(email, name, password)` in `identity/application`, die in einer Transaktion `select ... for update` auf eine Sperrzeile prüft, dass kein Admin existiert).
- Produces (alle mit Header `X-Setup-Code`):
  - `GET /api/setup` → `SetupStatus` als JSON (Geheimnisse nur `set`/`source`).
  - `POST /api/setup/admin {email, name, password}` → 201; 409 `SETUP_DONE` wenn Admin existiert; Passwortregeln wie bestehend (min. 12, Liste `common-passwords.txt`). Setzt Session-Cookie (eingeloggt).
  - Ab hier akzeptieren die übrigen `/api/setup/*`-Endpunkte auch eine Admin-Session statt des Codes.

- [x] **Step 1:** Tests: falscher Code → 403 `SETUP_CODE_INVALID`; richtiger Code → 201, Konto aktiv, Rolle ADMIN; zweiter Aufruf → 409; zwei parallele Aufrufe (`CompletableFuture`) → genau ein 201.
- [x] **Step 2–4:** FAIL → umsetzen → PASS.
- [x] **Step 5:** Commit `feat(setup): create first admin in setup`.

---

### Task 6: Einrichtung Schritt 2+3 – GitLab-PAT und Quellen

**Files:**
- Create: `setup/application/ListGitLabProjects.java`, `catalog/application/SaveSources.java`
- Modify: `identity/application/port/PatGateway.java` (neue Methode), `identity/adapter/out/GitLabHttpGateway.java` (Basis-URL pro Aufruf statt aus `Catalog`)
- Test: `setup/SetupGitLabIT.java` (GitLab per WireMock oder `HttpServer` aus JDK, wie in `ConnectGitLabIT`), `catalog/SaveSourcesTest.java`

**Interfaces:**
- Produces:
  - `PatGateway`: `ProjectPage projects(String baseUrl, String pat, String search, int page)` mit `record GitLabProject(long id, String pathWithNamespace, String name, String defaultBranch, List<String> branches)` und `record ProjectPage(List<GitLabProject> items, boolean hasMore)`; ruft `GET /api/v4/projects?membership=true&min_access_level=20&simple=true&per_page=50&page=&search=`; `branches` nur für die Live-Erkennung, per `GET /projects/:id/repository/branches?search=` für `prod|production|live|release`.
  - `POST /api/setup/gitlab {url, pat}` → prüft `account`, `tokenInfo` (Scopes `read_api` und `read_repository` Pflicht), speichert `GITLAB_URL`, `GITLAB_PAT`; Antwort `{username, expiresAt, scopes}`; Fehler `GITLAB_PAT_INVALID|GITLAB_PAT_EXPIRED|GITLAB_SCOPE_MISSING|GITLAB_UNREACHABLE` (422, Text aus `texts.de.ts`).
  - `GET /api/setup/gitlab/projects?search=&page=` → `ProjectPage`, `liveBranch`-Vorschlag je Projekt.
  - `PUT /api/setup/sources {vault: {path, mainBranch?}, projects: [{path, developBranch?, liveBranch, docs?, changelog?, readme?}]}` → `SaveSources.save(...)`: Upsert in `source`, andere auf `active=false`; Fehler, wenn `liveBranch == developBranch` oder Vault fehlt.
  - Nach der Einrichtung dieselben Endpunkte unter `/api/admin/sources` (Admin-Rolle) für die Seite „Quellen“.

- [x] **Step 1:** Tests: PAT ohne `read_repository` → 422 `GITLAB_SCOPE_MISSING`, nichts gespeichert; Projektliste über 3 Seiten (`X-Next-Page`) → `hasMore` korrekt; Live-Vorschlag `prod` wenn Branch existiert, sonst `null`; `PUT sources` ohne Vault → 422; danach `CatalogHolder.current()` enthält die Quellen.
- [x] **Step 2–4:** FAIL → umsetzen → PASS.
- [x] **Step 5:** Commit `feat(setup): connect gitlab with one pat and pick sources`.

---

### Task 7: Einrichtung Schritt 4 – KI prüfen

**Files:**
- Create: `setup/application/ProbeAi.java`
- Test: `setup/ProbeAiTest.java` (JDK-`HttpServer` als Fake-Anbieter)

**Interfaces:**
- Produces:
  - `record AiProbeResult(boolean chatOk, boolean embeddingOk, int embeddingDimensions, @Nullable String error)`
  - `ProbeAi.probe(String baseUrl, String apiKey, String chatModel, String embeddingModel) -> AiProbeResult` – ein Chat-Aufruf „Antworte mit OK“, ein Embedding für „test“; Dimension = Länge des Vektors; Timeout 20 s; Fehlermeldung ohne Key und ohne Antwortkörper.
  - `ProbeAi.models(String baseUrl, String apiKey) -> List<String>` – `GET {base}/models`; bei 404/Fehler leere Liste.
  - `GET /api/setup/ai/models?baseUrl=` (Key aus Body/Header `X-AI-Key` oder gespeichert), `POST /api/setup/ai {baseUrl, apiKey, chatModel, embeddingModel}` → speichert bei Erfolg alle fünf inkl. `AI_EMBEDDING_DIMENSIONS`, sonst 422 `AI_PROBE_FAILED` mit `chatOk`/`embeddingOk`.

- [x] **Step 1:** Tests: Fake liefert 1536-dim Embedding → `embeddingDimensions == 1536`; Fake `/models` 404 → `models()` leer; falscher Key (401) → `error` = „Schlüssel abgelehnt“, enthält den Key nicht.
- [x] **Step 2–4:** FAIL → umsetzen → PASS.
- [x] **Step 5:** Commit `feat(setup): probe ai provider and detect embedding dimensions`.

---

### Task 8: Einrichtung im Frontend

**Files:**
- Create: `frontend/src/features/setup/SetupPage.tsx`, `steps/CodeAdminStep.tsx`, `steps/GitLabStep.tsx`, `steps/SourcesStep.tsx`, `steps/AiStep.tsx`, `steps/DoneStep.tsx`, je `*.test.tsx`
- Create: `frontend/src/features/settings/SettingsPage.tsx`, `SourcesPage.tsx` (wiederverwenden der Step-Komponenten im Modus `admin`)
- Modify: `frontend/src/router.tsx` (`/einrichtung`, `/einstellungen`, `/quellen`), `frontend/src/shared/ui/AppShell.tsx:28-35` (bei `SETUP_REQUIRED` → `/einrichtung`), `frontend/src/shared/api/client.ts` (Typen, `apiPaths.setup`), `frontend/src/shared/texts.de.ts`

**Interfaces:**
- Consumes: Endpunkte aus Task 5–7.
- Produces: `SetupPage` liest `GET /api/setup`, springt zum ersten offenen Schritt; Code wird nur im Speicher (React-State) gehalten.

- [x] **Step 1: Failing tests**

```tsx
it('redirects to /einrichtung on SETUP_REQUIRED', async () => { /* fetch → 503 {code:'SETUP_REQUIRED'}; expect location /einrichtung */ })
it('locks fields that come from the environment', async () => {
  mockSetup({ sources: { GITLAB_URL: 'ENV' } })
  expect(await screen.findByLabelText('GitLab-Adresse')).toBeDisabled()
  expect(screen.getByText('aus der Umgebung')).toBeInTheDocument()
})
it('requires exactly one knowledge base', async () => { /* Weiter-Button disabled bis ein Projekt als Wissensbasis markiert */ })
it('falls back to free text when no model list', async () => { /* models → [] ⇒ textbox "Chat-Modell" */ })
it('never renders the PAT after submit', async () => { /* wie GitLabStep.test */ })
```

- [x] **Step 2–4:** FAIL → umsetzen (Stil wie `features/onboarding`) → PASS; `npm run check` grün.
- [x] **Step 5:** Manuell: `docker compose down -v && docker compose up -d --build`, Code aus Log, alle Schritte mit echtem PAT und Anbieter durchlaufen, danach Sync auf Statusseite grün.
- [x] **Step 6:** Commit `feat(setup): setup wizard and admin settings pages`.
