create table drift_finding (
    id bigint generated always as identity primary key,
    type text not null check (type in ('WIDERSPRUCH', 'FACHLICH_FEHLT', 'TECHNIK_FEHLT', 'DOKU_NICHT_GEPFLEGT')),
    source_ids bigint[] not null check (cardinality(source_ids) > 0),
    fingerprint text not null unique,
    origin text not null check (origin in ('NEU', 'BESTAND')),
    title text not null,
    text text not null,
    evidence jsonb not null default '[]'::jsonb,
    change_id bigint references change_entry(id) on delete set null,
    status text not null default 'OFFEN' check (status in ('OFFEN', 'IN_BEARBEITUNG', 'BEHOBEN', 'AKZEPTIERT')),
    status_reason text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index drift_finding_sources on drift_finding using gin (source_ids);
create index drift_finding_status on drift_finding (status, created_at desc);

create table drift_finding_status_history (
    id bigint generated always as identity primary key,
    finding_id bigint not null references drift_finding(id) on delete cascade,
    from_status text check (from_status is null or from_status in ('OFFEN', 'IN_BEARBEITUNG', 'BEHOBEN', 'AKZEPTIERT')),
    to_status text not null check (to_status in ('OFFEN', 'IN_BEARBEITUNG', 'BEHOBEN', 'AKZEPTIERT')),
    actor_id bigint references app_user(id) on delete set null,
    reason text,
    changed_at timestamptz not null default now()
);

create index drift_finding_history_finding on drift_finding_status_history (finding_id, id);
