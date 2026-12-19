BEGIN;

DO $seed$
BEGIN
    IF current_database() <> 'openbrain' THEN
        RAISE EXCEPTION 'This fixture only supports the local openbrain database';
    END IF;
    IF (SELECT count(*) FROM app_user) <> 1
            OR NOT EXISTS (
                SELECT 1 FROM app_user
                WHERE email = 'demo-admin@openbrain.local' AND status = 'ACTIVE' AND role = 'ADMIN'
            ) THEN
        RAISE EXCEPTION 'Expected the isolated local demo admin as the only user';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM source WHERE gitlab_path = 'demo/knowledge-vault' AND kind = 'VAULT')
            OR NOT EXISTS (SELECT 1 FROM source WHERE gitlab_path = 'demo/lumenpay-checkout' AND kind = 'PROJECT') THEN
        RAISE EXCEPTION 'Configure the local demo vault and LumenPay project before seeding';
    END IF;
END
$seed$;

CREATE TEMP TABLE demo_ids ON COMMIT DROP AS
SELECT
    (SELECT id FROM app_user WHERE email = 'demo-admin@openbrain.local') AS user_id,
    (SELECT id FROM source WHERE gitlab_path = 'demo/knowledge-vault') AS vault_id,
    (SELECT id FROM source WHERE gitlab_path = 'demo/lumenpay-checkout') AS project_id;

UPDATE source
SET gitlab_project_id = 94102, updated_at = now()
WHERE id = (SELECT project_id FROM demo_ids);

UPDATE app_user
SET gitlab_username = 'demo-admin', updated_at = now()
WHERE id = (SELECT user_id FROM demo_ids);

CREATE TEMP TABLE demo_snapshot_refs (
    source_id bigint NOT NULL,
    ref text NOT NULL,
    commit_sha text NOT NULL,
    age interval NOT NULL,
    PRIMARY KEY (source_id, ref)
) ON COMMIT DROP;

INSERT INTO demo_snapshot_refs (source_id, ref, commit_sha, age)
SELECT vault_id, 'MAIN', 'a100000000000000000000000000000000000001', interval '2 days' FROM demo_ids
UNION ALL
SELECT project_id, 'DEVELOP', 'a200000000000000000000000000000000000002', interval '1 day' FROM demo_ids
UNION ALL
SELECT project_id, 'LIVE', 'a300000000000000000000000000000000000003', interval '12 days' FROM demo_ids;

UPDATE source_snapshot old
SET status = 'SUPERSEDED', finished_at = now()
FROM demo_snapshot_refs fixture
WHERE old.source_id = fixture.source_id AND old.ref = fixture.ref
  AND old.status = 'ACTIVE' AND old.commit_sha <> fixture.commit_sha;

INSERT INTO source_snapshot (source_id, ref, commit_sha, status, created_at, finished_at)
SELECT source_id, ref, commit_sha, 'ACTIVE', now() - age, now() - age
FROM demo_snapshot_refs fixture
WHERE NOT EXISTS (
    SELECT 1 FROM source_snapshot existing
    WHERE existing.source_id = fixture.source_id AND existing.ref = fixture.ref
      AND existing.commit_sha = fixture.commit_sha
);

UPDATE source_snapshot snapshot
SET status = 'ACTIVE', failure_reason = NULL, finished_at = now() - fixture.age
FROM demo_snapshot_refs fixture
WHERE snapshot.source_id = fixture.source_id AND snapshot.ref = fixture.ref
  AND snapshot.commit_sha = fixture.commit_sha;

INSERT INTO sync_status (source_id, ref, last_attempt_at, last_success_at, error, warnings)
SELECT source_id, ref, now() - age, now() - age, NULL, '{}'
FROM demo_snapshot_refs
ON CONFLICT (source_id, ref) DO UPDATE
SET last_attempt_at = EXCLUDED.last_attempt_at,
    last_success_at = EXCLUDED.last_success_at,
    error = NULL,
    warnings = '{}';

CREATE TEMP TABLE demo_docs (
    source_path text NOT NULL,
    ref text NOT NULL,
    commit_sha text NOT NULL,
    path text NOT NULL,
    type text NOT NULL,
    title text NOT NULL,
    frontmatter jsonb NOT NULL,
    tags text[] NOT NULL,
    changed_at timestamptz NOT NULL,
    commits_behind integer NOT NULL,
    anchor text NOT NULL,
    body text NOT NULL,
    PRIMARY KEY (source_path, ref, path)
) ON COMMIT DROP;

INSERT INTO demo_docs VALUES
('demo/knowledge-vault', 'MAIN', 'a100000000000000000000000000000000000001',
 'README.md', 'NOTE', 'LumenPay Wissensbasis',
 '{"domain":"Digital Payments","project":"LumenPay Checkout","demo":true}', ARRAY['lumenpay','domain'],
 now() - interval '2 days', 0, 'lumenpay-wissensbasis',
$body$Diese Wissensbasis beschreibt die fiktive LumenPay-Plattform für Online-Zahlungen und Rechnungen.

Fachlicher Schwerpunkt: sichere Checkout-Wiederholungen, nachvollziehbare Zahlungszustände und tägliche Händler-Abrechnungen.

Verbindliche Domain-Regeln stehen in `domains/payment-processing.md`. Die Projektübersicht und technische Abläufe liegen unter `projects/lumenpay/`.

Alle Namen, Kennzahlen und Abläufe in diesem Bereich sind synthetische Demodaten.$body$),
('demo/knowledge-vault', 'MAIN', 'a100000000000000000000000000000000000001',
 'domains/payment-processing.md', 'DOC', 'Zahlungsdomäne',
 '{"domain":"Digital Payments","demo":true}', ARRAY['domain','payments'],
 now() - interval '2 days', 0, 'zahlungsdomaene',
$body$LumenPay verarbeitet Kartenzahlungen für fiktive Online-Händler im Euroraum.

Eine Zahlung durchläuft die Zustände `CREATED`, `AUTHORIZED`, `CAPTURED`, `SETTLED` oder `FAILED`. Geldbeträge werden als ganzzahlige Centwerte gespeichert; Rundungen in Fließkommazahlen sind unzulässig.

Jeder Checkout-Aufruf enthält einen Idempotency-Key. Wiederholungen mit demselben Schlüssel und demselben Request liefern innerhalb von 24 Stunden dasselbe Ergebnis. Derselbe Schlüssel mit abweichendem Request-Inhalt wird abgelehnt.

Händler-Auszahlungen werden am Folgetag gebündelt. Rückerstattungen referenzieren immer die ursprüngliche Zahlung.$body$),
('demo/knowledge-vault', 'MAIN', 'a100000000000000000000000000000000000001',
 'projects/lumenpay/checkout-api.md', 'DOC', 'Checkout-API',
 '{"domain":"Digital Payments","project":"LumenPay Checkout","demo":true}', ARRAY['lumenpay','api'],
 now() - interval '2 days', 0, 'checkout-api',
$body$Die Checkout-API nimmt `POST /v1/checkouts` mit Händler-ID, Betrag in Cent, Währung und Idempotency-Key entgegen.

Eine erfolgreiche Autorisierung liefert eine Payment-ID und den Zustand `AUTHORIZED`. Die API gibt keine Kartennummern oder Prüfwerte zurück. Für Fehler sind die stabilen Codes `PAYMENT_DECLINED`, `INVALID_AMOUNT` und `IDEMPOTENCY_CONFLICT` vorgesehen.

Jede Anfrage erhält eine Correlation-ID. Logs enthalten nur Payment-ID, Händler-ID und Fehlercode, keine Karten- oder Zugangsdaten.$body$),
('demo/knowledge-vault', 'MAIN', 'a100000000000000000000000000000000000001',
 'projects/lumenpay/idempotency.md', 'DOC', 'Idempotenz und Wiederholungen',
 '{"domain":"Digital Payments","project":"LumenPay Checkout","demo":true}', ARRAY['lumenpay','reliability'],
 now() - interval '1 day', 0, 'idempotenz-und-wiederholungen',
$body$Die fachliche Idempotenzfrist beträgt 24 Stunden ab dem ersten erfolgreichen Request.

Ein identischer Request mit demselben Key gibt dieselbe Payment-ID und denselben Status zurück. Abweichender Betrag oder abweichende Währung mit einem bereits verwendeten Key erzeugen `IDEMPOTENCY_CONFLICT`.

Die aktuelle LIVE-Dokumentation des Checkout-Projekts nennt noch eine Frist von 72 Stunden. Diese Abweichung ist ein offener Demo-Befund und muss vor dem nächsten Release abgestimmt werden.$body$),
('demo/knowledge-vault', 'MAIN', 'a100000000000000000000000000000000000001',
 'projects/lumenpay/settlement.md', 'DOC', 'Settlement und Rückerstattungen',
 '{"domain":"Digital Payments","project":"LumenPay Checkout","demo":true}', ARRAY['lumenpay','settlement'],
 now() - interval '2 days', 0, 'settlement-und-rueckerstattungen',
$body$Der Settlement-Lauf fasst am Folgetag alle erfassten Captures eines Händlers zusammen.

Jede Auszahlungsposition enthält Payment-ID, Betrag in Cent, Währung und Settlement-Referenz. Rückerstattungen werden als eigene, negative Ledger-Buchung mit Verweis auf die ursprüngliche Payment-ID geführt.

Ein Settlement ist nach Freigabe unveränderlich. Korrekturen erfolgen über eine neue Ausgleichsbuchung, nicht durch Überschreiben des historischen Laufs.$body$),
('demo/knowledge-vault', 'MAIN', 'a100000000000000000000000000000000000001',
 'projects/lumenpay/operations.md', 'DOC', 'Betrieb und Sicherheit',
 '{"domain":"Digital Payments","project":"LumenPay Checkout","demo":true}', ARRAY['lumenpay','operations'],
 now() - interval '2 days', 0, 'betrieb-und-sicherheit',
$body$Webhook-Aufrufe werden anhand ihrer Signatur und eines Zeitfensters von fünf Minuten geprüft. Wiederholte Events sind anhand der Event-ID idempotent.

Der Checkout-Dienst protokolliert technische Kennzahlen ohne Zahlungsgeheimnisse. Die Bereitschaftsprüfung überwacht Autorisierungsfehler, Latenz und Rückstau im Settlement.

Vor einem Rollout müssen der Wiederholungszeitraum, die Metrik-Alarme und der Rückfallpfad dokumentiert sein.$body$),
('demo/lumenpay-checkout', 'LIVE', 'a300000000000000000000000000000000000003',
 'README.md', 'README', 'LumenPay Checkout Platform',
 '{"project":"LumenPay Checkout","domain":"Digital Payments","branch":"main","demo":true}', ARRAY['lumenpay','checkout'],
 now() - interval '12 days', 1, 'lumenpay-checkout',
$body$# LumenPay Checkout Platform

Fiktiver Zahlungs- und Rechnungsdienst für Online-Händler. Der Checkout nimmt Beträge als Centwerte an und erstellt eine Payment-ID für jede erfolgreiche Autorisierung.

## Wiederholungen

Ein Idempotency-Key hält seine Zuordnung 72 Stunden vor. Identische Requests können in dieser Zeit erneut gesendet werden und erhalten dieselbe Payment-ID.

## Bausteine

- Checkout API: Validierung und Autorisierung
- Ledger: unveränderliche Zahlungs- und Erstattungsbuchungen
- Settlement: gebündelte Händlerauszahlung am Folgetag

Siehe `docs/checkout-flow.md` für den technischen Ablauf.$body$),
('demo/lumenpay-checkout', 'LIVE', 'a300000000000000000000000000000000000003',
 'CHANGELOG.md', 'CHANGELOG', 'Änderungsprotokoll',
 '{"project":"LumenPay Checkout","demo":true}', ARRAY['lumenpay','changelog'],
 now() - interval '10 days', 0, 'aenderungsprotokoll',
$body$# Änderungsprotokoll

## 1.2.0

- Checkout akzeptiert Idempotency-Keys und liefert bei identischen Wiederholungen dieselbe Payment-ID.
- Die aktuelle Implementierung bewahrt die Zuordnung für 72 Stunden auf.
- Settlement-Läufe erzeugen nachvollziehbare Händler-Auszahlungspositionen.$body$),
('demo/lumenpay-checkout', 'LIVE', 'a300000000000000000000000000000000000003',
 'docs/checkout-flow.md', 'DOC', 'Checkout-Ablauf',
 '{"project":"LumenPay Checkout","demo":true}', ARRAY['lumenpay','architecture'],
 now() - interval '12 days', 2, 'checkout-ablauf',
$body$Der Checkout validiert Händler, Währung und positiven Centbetrag, bevor er eine Autorisierung anfordert.

Der Idempotency-Key wird zusammen mit einem Hash des Request-Inhalts gespeichert. Ein gleicher Key mit gleichem Hash gibt das gespeicherte Ergebnis zurück; ein anderer Hash wird abgelehnt.

Nach erfolgreichem Capture schreibt das Ledger eine unveränderliche Buchung. Der Settlement-Dienst sammelt freigegebene Buchungen für die Auszahlung am Folgetag.$body$),
('demo/lumenpay-checkout', 'DEVELOP', 'a200000000000000000000000000000000000002',
 'README.md', 'README', 'LumenPay Checkout Platform',
 '{"project":"LumenPay Checkout","domain":"Digital Payments","branch":"develop","demo":true}', ARRAY['lumenpay','checkout'],
 now() - interval '1 day', 0, 'lumenpay-checkout',
$body$# LumenPay Checkout Platform

Fiktiver Zahlungs- und Rechnungsdienst für Online-Händler. Beträge werden als Centwerte validiert; jede Autorisierung erzeugt eine stabile Payment-ID.

## Wiederholungen

Die abgestimmte Domain-Regel begrenzt Idempotency-Keys auf 24 Stunden. Gleiche Requests innerhalb dieses Fensters geben dieselbe Payment-ID zurück; veränderte Requests werden als Konflikt abgewiesen.

## Geplante Änderung

Der nächste Release soll die aktuelle LIVE-Aufbewahrung von 72 Stunden an die fachliche 24-Stunden-Frist angleichen.$body$),
('demo/lumenpay-checkout', 'DEVELOP', 'a200000000000000000000000000000000000002',
 'CHANGELOG.md', 'CHANGELOG', 'Änderungsprotokoll',
 '{"project":"LumenPay Checkout","demo":true}', ARRAY['lumenpay','changelog'],
 now() - interval '1 day', 0, 'aenderungsprotokoll',
$body$# Änderungen in Vorbereitung

## Unveröffentlicht

- Idempotency-Aufbewahrung von 72 auf 24 Stunden angleichen.
- Konflikte mit demselben Key und abweichendem Request-Inhalt mit `IDEMPOTENCY_CONFLICT` beantworten.
- Metrik für ablaufende Idempotency-Einträge ergänzen.$body$),
('demo/lumenpay-checkout', 'DEVELOP', 'a200000000000000000000000000000000000002',
 'docs/checkout-flow.md', 'DOC', 'Checkout-Ablauf',
 '{"project":"LumenPay Checkout","demo":true}', ARRAY['lumenpay','architecture'],
 now() - interval '1 day', 0, 'checkout-ablauf',
$body$Der Checkout validiert Händler, Währung und positiven Centbetrag, bevor er eine Autorisierung anfordert.

Idempotency-Keys sind 24 Stunden gültig. Ein gleicher Key mit gleichem Request-Hash gibt das gespeicherte Ergebnis zurück; ein anderer Hash wird abgelehnt.

Nach erfolgreichem Capture schreibt das Ledger eine unveränderliche Buchung. Der Settlement-Dienst sammelt freigegebene Buchungen für die Auszahlung am Folgetag.$body$);

INSERT INTO document (
    snapshot_id, path, type, title, frontmatter, tags, last_commit, last_changed_at, last_author, commits_behind
)
SELECT snapshot.id, fixture.path, fixture.type, fixture.title, fixture.frontmatter, fixture.tags,
       fixture.commit_sha, fixture.changed_at, 'LumenPay Demo Team', fixture.commits_behind
FROM demo_docs fixture
JOIN source source_row ON source_row.gitlab_path = fixture.source_path
JOIN source_snapshot snapshot
  ON snapshot.source_id = source_row.id AND snapshot.ref = fixture.ref AND snapshot.commit_sha = fixture.commit_sha
ON CONFLICT (snapshot_id, path) DO UPDATE
SET type = EXCLUDED.type,
    title = EXCLUDED.title,
    frontmatter = EXCLUDED.frontmatter,
    tags = EXCLUDED.tags,
    last_commit = EXCLUDED.last_commit,
    last_changed_at = EXCLUDED.last_changed_at,
    last_author = EXCLUDED.last_author,
    commits_behind = EXCLUDED.commits_behind;

INSERT INTO chunk (document_id, position, heading_path, anchor, text, content_hash)
SELECT document.id, 0, ARRAY[fixture.title], fixture.anchor, fixture.body, md5(fixture.body)
FROM demo_docs fixture
JOIN source source_row ON source_row.gitlab_path = fixture.source_path
JOIN source_snapshot snapshot
  ON snapshot.source_id = source_row.id AND snapshot.ref = fixture.ref AND snapshot.commit_sha = fixture.commit_sha
JOIN document ON document.snapshot_id = snapshot.id AND document.path = fixture.path
ON CONFLICT (document_id, position) DO UPDATE
SET heading_path = EXCLUDED.heading_path,
    anchor = EXCLUDED.anchor,
    text = EXCLUDED.text,
    content_hash = EXCLUDED.content_hash;

DELETE FROM doc_link link
USING document document_row, source_snapshot snapshot, source source_row
WHERE link.document_id = document_row.id
  AND document_row.snapshot_id = snapshot.id
  AND snapshot.source_id = source_row.id
  AND snapshot.commit_sha IN (
      'a100000000000000000000000000000000000001',
      'a200000000000000000000000000000000000002',
      'a300000000000000000000000000000000000003'
  )
  AND source_row.gitlab_path IN ('demo/knowledge-vault', 'demo/lumenpay-checkout');

WITH link_rows(source_path, ref, source_doc, target_doc, alias) AS (VALUES
    ('demo/knowledge-vault', 'MAIN', 'README.md', 'domains/payment-processing.md', 'Zahlungsdomäne'),
    ('demo/knowledge-vault', 'MAIN', 'README.md', 'projects/lumenpay/checkout-api.md', 'Checkout-API'),
    ('demo/knowledge-vault', 'MAIN', 'domains/payment-processing.md', 'projects/lumenpay/idempotency.md', 'Idempotenz'),
    ('demo/knowledge-vault', 'MAIN', 'domains/payment-processing.md', 'projects/lumenpay/settlement.md', 'Settlement'),
    ('demo/knowledge-vault', 'MAIN', 'projects/lumenpay/checkout-api.md', 'projects/lumenpay/idempotency.md', 'Idempotenz und Wiederholungen'),
    ('demo/knowledge-vault', 'MAIN', 'projects/lumenpay/checkout-api.md', 'projects/lumenpay/operations.md', 'Betrieb und Sicherheit'),
    ('demo/lumenpay-checkout', 'LIVE', 'README.md', 'docs/checkout-flow.md', 'Checkout-Ablauf'),
    ('demo/lumenpay-checkout', 'DEVELOP', 'README.md', 'docs/checkout-flow.md', 'Checkout-Ablauf')
)
INSERT INTO doc_link (document_id, position, target, alias, embed, status, target_path)
SELECT source_doc.id,
       row_number() OVER (PARTITION BY source_doc.id ORDER BY links.target_doc)::integer,
       links.target_doc, links.alias, false, 'RESOLVED', target_doc.path
FROM link_rows links
JOIN source source_row ON source_row.gitlab_path = links.source_path
JOIN source_snapshot snapshot ON snapshot.source_id = source_row.id
    AND snapshot.ref = links.ref
    AND snapshot.commit_sha = CASE links.ref
        WHEN 'MAIN' THEN 'a100000000000000000000000000000000000001'
        WHEN 'DEVELOP' THEN 'a200000000000000000000000000000000000002'
        ELSE 'a300000000000000000000000000000000000003'
    END
JOIN document source_doc ON source_doc.snapshot_id = snapshot.id AND source_doc.path = links.source_doc
JOIN document target_doc ON target_doc.snapshot_id = snapshot.id AND target_doc.path = links.target_doc;

INSERT INTO change_entry (
    source_id, kind, normalized_key, occurred_at, author, commit_sha, path, version, text, stage, live_since
)
SELECT vault_id, 'VAULT', 'lumenpay-idempotency-24h', now() - interval '1 day',
       'LumenPay Domain Team', 'a100000000000000000000000000000000000001',
       'projects/lumenpay/idempotency.md', '2026-12',
       'Domain-Regel bestätigt: Idempotency-Keys sind 24 Stunden gültig.', 'NOT_LIVE', NULL
FROM demo_ids
UNION ALL
SELECT project_id, 'CHANGELOG', 'lumenpay-idempotency-live-72h', now() - interval '12 days',
       'LumenPay Demo Team', 'a300000000000000000000000000000000000003',
       'CHANGELOG.md', '1.2.0',
       'LIVE-Verhalten: Idempotency-Keys bleiben derzeit 72 Stunden gültig.', 'LIVE', now() - interval '12 days'
FROM demo_ids
UNION ALL
SELECT project_id, 'CHANGELOG', 'lumenpay-idempotency-proposed-24h', now() - interval '1 day',
       'LumenPay Demo Team', 'a200000000000000000000000000000000000002',
       'CHANGELOG.md', '1.3.0',
       'Entwurf: Idempotency-Aufbewahrung auf die Domain-Frist von 24 Stunden angleichen.', 'NOT_LIVE', NULL
FROM demo_ids
ON CONFLICT (source_id, kind, normalized_key) DO UPDATE
SET occurred_at = EXCLUDED.occurred_at,
    author = EXCLUDED.author,
    commit_sha = EXCLUDED.commit_sha,
    path = EXCLUDED.path,
    version = EXCLUDED.version,
    text = EXCLUDED.text,
    stage = EXCLUDED.stage,
    live_since = EXCLUDED.live_since;

INSERT INTO drift_finding (
    type, source_ids, fingerprint, origin, title, text, evidence, change_id, status, status_reason, created_at, updated_at
)
SELECT 'WIDERSPRUCH',
       ARRAY[ids.vault_id, ids.project_id]::bigint[],
       'demo:lumenpay:idempotency-window',
       'NEU',
       'Idempotency-Frist weicht zwischen Domain und LIVE-Code ab',
       'Die Wissensbasis nennt 24 Stunden, die aktuelle LIVE-Dokumentation des Checkout-Projekts dagegen 72 Stunden. Die geplante Anpassung ist noch nicht live.',
       jsonb_build_array(
           jsonb_build_object('kind', 'QUOTE', 'source', ids.vault_id, 'path', 'projects/lumenpay/idempotency.md',
               'ref', 'MAIN', 'commit', 'a100000000000000000000000000000000000001',
               'text', 'Die fachliche Idempotenzfrist beträgt 24 Stunden ab dem ersten erfolgreichen Request.'),
           jsonb_build_object('kind', 'QUOTE', 'source', ids.project_id, 'path', 'README.md',
               'ref', 'LIVE', 'commit', 'a300000000000000000000000000000000000003',
               'text', 'Ein Idempotency-Key hält seine Zuordnung 72 Stunden vor.')
       ),
       (SELECT id FROM change_entry WHERE source_id = ids.project_id AND normalized_key = 'lumenpay-idempotency-proposed-24h'),
       'OFFEN', NULL, now() - interval '1 day', now()
FROM demo_ids ids
ON CONFLICT (fingerprint) DO UPDATE
SET source_ids = EXCLUDED.source_ids,
    title = EXCLUDED.title,
    text = EXCLUDED.text,
    evidence = EXCLUDED.evidence,
    change_id = EXCLUDED.change_id,
    status = 'OFFEN',
    status_reason = NULL,
    updated_at = now();

INSERT INTO drift_finding (
    type, source_ids, fingerprint, origin, title, text, evidence, change_id, status, created_at, updated_at
)
SELECT 'DOKU_NICHT_GEPFLEGT',
       ARRAY[ids.project_id]::bigint[],
       'demo:lumenpay:webhook-signature-docs',
       'BESTAND',
       'Webhook-Signatur ist in der Projektdokumentation nicht beschrieben',
       'Der Checkout verarbeitet signierte Webhook-Ereignisse. Im aktuellen Projekt-README und im Ablaufdokument fehlt eine Beschreibung der Prüfung und des Zeitfensters.',
       jsonb_build_array(
           jsonb_build_object('kind', 'SEARCHED_AREA', 'source', ids.project_id,
               'paths', jsonb_build_array('README.md', 'docs/checkout-flow.md'),
               'rejectedCandidates', jsonb_build_array())
       ),
       NULL, 'IN_BEARBEITUNG', now() - interval '5 days', now()
FROM demo_ids ids
ON CONFLICT (fingerprint) DO UPDATE
SET source_ids = EXCLUDED.source_ids,
    title = EXCLUDED.title,
    text = EXCLUDED.text,
    evidence = EXCLUDED.evidence,
    status = 'IN_BEARBEITUNG',
    status_reason = NULL,
    updated_at = now();

DELETE FROM finding_owner
WHERE finding_id IN (
    SELECT id FROM drift_finding
    WHERE fingerprint IN ('demo:lumenpay:idempotency-window', 'demo:lumenpay:webhook-signature-docs')
);

INSERT INTO finding_owner (finding_id, owner)
SELECT id, 'demo-admin'
FROM drift_finding
WHERE fingerprint IN ('demo:lumenpay:idempotency-window', 'demo:lumenpay:webhook-signature-docs')
ON CONFLICT (finding_id, owner) DO NOTHING;

INSERT INTO user_settings (user_id, onboarding_step, onboarding_done, work_style, uses_obsidian, notify_by_email)
SELECT user_id, 5, true, 'DEVELOPMENT', false, true FROM demo_ids
ON CONFLICT (user_id) DO UPDATE
SET onboarding_step = 5, onboarding_done = true, work_style = 'DEVELOPMENT',
    uses_obsidian = false, notify_by_email = true;

DELETE FROM context_circle
WHERE owner_id = (SELECT user_id FROM demo_ids) AND name = 'LumenPay Projektwissen';

WITH circle AS (
    INSERT INTO context_circle (owner_id, name, description, visibility)
    SELECT user_id, 'LumenPay Projektwissen',
           'Domain-Regeln, Checkout-Architektur und Betriebswissen für die synthetische LumenPay-Demo.',
           'private'
    FROM demo_ids
    RETURNING id
)
INSERT INTO context_item (circle_id, type, name, active, requires_auth, payload, position)
SELECT id, 'data', 'Idempotenzregel',
       true, false,
       '{"content":"Idempotency-Keys gelten 24 Stunden. Gleiche Requests liefern dasselbe Ergebnis; veränderte Requests erzeugen IDEMPOTENCY_CONFLICT."}'::jsonb,
       0
FROM circle
UNION ALL
SELECT id, 'prompt', 'Checkout-Architektur',
       true, false,
       '{"content":"Erkläre Antworten entlang Checkout API, Ledger und Settlement. Nenne Beträge stets in Cent und kennzeichne die LIVE-Abweichung von 72 Stunden."}'::jsonb,
       1
FROM circle;

DELETE FROM upload
WHERE owner_id = (SELECT user_id FROM demo_ids) AND filename = 'lumenpay-domain-brief.md';

WITH brief AS (
    SELECT
        user_id,
$body$# LumenPay Domain-Briefing

- Domäne: digitale Zahlungen und Händlerabrechnung im Euroraum.
- Fachliche Idempotenzfrist: 24 Stunden ab dem ersten erfolgreichen Request.
- LIVE-README: derzeit 72 Stunden; offene Abweichung zur Domänenspezifikation.
- Checkout-Beträge sind ganzzahlige Centwerte.
- Settlement wird am Folgetag erstellt; Korrekturen sind neue Ledger-Buchungen.
- Webhook-Signaturen und fünfminütige Zeitfenster müssen in der Projektdokumentation ergänzt werden.

Dieses Dokument und alle genannten Produktnamen sind synthetische Testdaten.$body$::text AS content
    FROM demo_ids
),
created AS (
    INSERT INTO upload (owner_id, filename, content_type, size_bytes, content, text_content, chunk_count)
    SELECT user_id, 'lumenpay-domain-brief.md', 'text/markdown',
           octet_length(content), convert_to(content, 'UTF8'), content, 1
    FROM brief
    RETURNING id, owner_id, text_content
)
INSERT INTO upload_chunk (upload_id, owner_id, position, content)
SELECT id, owner_id, 0, text_content FROM created;

DELETE FROM agent_definition
WHERE owner_id = (SELECT user_id FROM demo_ids) AND name = 'LumenPay Wissens-Check';

WITH created AS (
    INSERT INTO agent_definition (
        owner_id, name, description, visibility, enabled, trigger_type, steps, max_runtime_min
    )
    SELECT user_id, 'LumenPay Wissens-Check',
           'Prüft Domain-Wissen auf nachvollziehbare Regeln und offene Dokumentationslücken. Synthetische Demo, nur manuell ausführbar.',
           'private', true, 'MANUAL',
           '[{"type":"ASK","prompt":"Fasse die LumenPay-Checkout-Regeln zusammen. Prüfe besonders die Idempotenzfrist, Beträge in Cent und Settlement am Folgetag. Kennzeichne den Unterschied zwischen 24 Stunden in der Wissensbasis und 72 Stunden im LIVE-README.","mode":"FRAGE","sources":[]}]',
           5
    FROM demo_ids
    RETURNING id
)
INSERT INTO agent_execution (
    agent_id, status, trigger_type, input, output, step_results, logs, started_at, completed_at
)
SELECT id, 'SUCCEEDED', 'MANUAL',
       'Prüfe die aktuellen LumenPay-Regeln.',
       'Die Domain spezifiziert 24 Stunden; das LIVE-README nennt 72 Stunden. Beträge werden in Cent geführt und Settlement erfolgt am Folgetag. Die Fristabweichung bleibt offen.',
       '[{"status":"SUCCEEDED","output":"Domain 24 h; LIVE-Dokumentation 72 h. Offene Abweichung erkannt."}]',
       'Lokaler synthetischer Demo-Lauf; kein externer Dienst aufgerufen.',
       now() - interval '3 hours', now() - interval '3 hours'
FROM created;

DELETE FROM doc_run
WHERE source_id = (SELECT project_id FROM demo_ids)
  AND created_by = (SELECT user_id FROM demo_ids)
  AND target_folder IN ('demo/lumenpay/generated/technical', 'demo/lumenpay/generated/spec');

CREATE TEMP TABLE demo_doc_run_ids (kind text PRIMARY KEY, id bigint NOT NULL) ON COMMIT DROP;

WITH created AS (
    INSERT INTO doc_run (
        source_id, template, target_kind, target_folder, commit_sha, status,
        masked_secrets, created_by, created_at, finished_at
    )
    SELECT project_id, 'TECH_DOCS', 'VAULT', 'demo/lumenpay/generated/technical',
           'a200000000000000000000000000000000000002', 'DONE', 0, user_id,
           now() - interval '2 days', now() - interval '2 days'
    FROM demo_ids
    RETURNING id
)
INSERT INTO demo_doc_run_ids (kind, id)
SELECT 'technical', id FROM created;

INSERT INTO doc_run_file (run_id, path, content, content_hash, source_paths)
SELECT id, 'lumenpay-checkout-architecture.md',
$body$# LumenPay Checkout: technische Übersicht

## Komponenten

1. Checkout API validiert Händler, Betrag in Cent und Idempotency-Key.
2. Payment Store bindet den Key für 24 Stunden an den Request-Hash.
3. Ledger speichert Captures und Erstattungen unveränderlich.
4. Settlement bündelt freigegebene Buchungen am Folgetag.

## Betrieb

Jede Anfrage erhält eine Correlation-ID. Webhooks werden signiert geprüft; Wiederholungen werden anhand ihrer Event-ID erkannt.$body$,
md5($body$# LumenPay Checkout: technische Übersicht

## Komponenten

1. Checkout API validiert Händler, Betrag in Cent und Idempotency-Key.
2. Payment Store bindet den Key für 24 Stunden an den Request-Hash.
3. Ledger speichert Captures und Erstattungen unveränderlich.
4. Settlement bündelt freigegebene Buchungen am Folgetag.

## Betrieb

Jede Anfrage erhält eine Correlation-ID. Webhooks werden signiert geprüft; Wiederholungen werden anhand ihrer Event-ID erkannt.$body$),
ARRAY['README.md', 'docs/checkout-flow.md']
FROM demo_doc_run_ids WHERE kind = 'technical';

WITH created AS (
    INSERT INTO doc_run (
        source_id, template, target_kind, target_folder, commit_sha, base_run_id, status,
        masked_secrets, created_by, created_at, finished_at
    )
    SELECT ids.project_id, 'SPEC', 'VAULT', 'demo/lumenpay/generated/spec',
           'a200000000000000000000000000000000000002', base.id, 'DONE', 0, ids.user_id,
           now() - interval '1 day', now() - interval '1 day'
    FROM demo_ids ids
    JOIN demo_doc_run_ids base ON base.kind = 'technical'
    RETURNING id
)
INSERT INTO demo_doc_run_ids (kind, id)
SELECT 'spec', id FROM created;

INSERT INTO doc_run_file (run_id, path, content, content_hash, source_paths)
SELECT id, 'lumenpay-checkout-spec.md',
$body$# LumenPay Checkout: Domänenspezifikation

## Idempotenz

Idempotency-Keys gelten 24 Stunden ab dem ersten erfolgreichen Request. Gleiche Keys und gleiche Request-Inhalte liefern dieselbe Payment-ID. Gleiche Keys mit abweichendem Inhalt werden mit `IDEMPOTENCY_CONFLICT` abgelehnt.

## Geldbeträge

Beträge werden als positive ganzzahlige Centwerte verarbeitet. Fließkomma-Rundungen sind nicht zulässig.

## Settlement

Captures werden am Folgetag gebündelt. Freigegebene Settlement-Läufe bleiben unveränderlich; Korrekturen erfolgen als neue Ledger-Buchung.$body$,
md5($body$# LumenPay Checkout: Domänenspezifikation

## Idempotenz

Idempotency-Keys gelten 24 Stunden ab dem ersten erfolgreichen Request. Gleiche Keys und gleiche Request-Inhalte liefern dieselbe Payment-ID. Gleiche Keys mit abweichendem Inhalt werden mit `IDEMPOTENCY_CONFLICT` abgelehnt.

## Geldbeträge

Beträge werden als positive ganzzahlige Centwerte verarbeitet. Fließkomma-Rundungen sind nicht zulässig.

## Settlement

Captures werden am Folgetag gebündelt. Freigegebene Settlement-Läufe bleiben unveränderlich; Korrekturen erfolgen als neue Ledger-Buchung.$body$),
ARRAY['README.md', 'CHANGELOG.md', 'docs/checkout-flow.md']
FROM demo_doc_run_ids WHERE kind = 'spec';

COMMIT;
