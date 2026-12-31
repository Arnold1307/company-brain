create table change_entry (
    id bigint generated always as identity primary key,
    source_id bigint not null references source(id) on delete cascade,
    kind text not null check (kind in ('CHANGELOG', 'VAULT')),
    normalized_key text not null,
    occurred_at timestamptz not null,
    author text not null,
    commit_sha text not null,
    path text not null,
    version text,
    text text not null,
    stage text not null check (stage in ('NOT_LIVE', 'LIVE')),
    live_since timestamptz,
    unique (source_id, kind, normalized_key),
    check ((stage = 'LIVE') = (live_since is not null))
);

create index change_entry_source_time on change_entry (source_id, occurred_at desc);
