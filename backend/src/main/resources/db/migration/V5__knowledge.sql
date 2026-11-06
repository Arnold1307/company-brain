-- The knowledge store: one snapshot per synced commit of a source and ref, its documents, their heading sections
-- (chunks) and their wikilinks. A snapshot is BUILDING while ingestion writes it, then ACTIVE or FAILED. Activation
-- runs in one transaction and supersedes the previous ACTIVE snapshot of the same source and ref, so readers always
-- see exactly one complete state. Reads join the ACTIVE snapshot and filter on the readable source ids.
create table source_snapshot (
    id             bigint generated always as identity primary key,
    source_id      bigint      not null references source (id),
    ref            text        not null check (ref in ('MAIN', 'DEVELOP', 'LIVE')),
    commit_sha     text        not null,
    status         text        not null default 'BUILDING'
                               check (status in ('BUILDING', 'ACTIVE', 'SUPERSEDED', 'FAILED')),
    failure_reason text,
    created_at     timestamptz not null default now(),
    finished_at    timestamptz
);

-- at most one active state per source and ref
create unique index source_snapshot_one_active on source_snapshot (source_id, ref) where status = 'ACTIVE';

create table document (
    id               bigint generated always as identity primary key,
    snapshot_id      bigint      not null references source_snapshot (id) on delete cascade,
    path             text        not null,
    type             text        not null check (type in ('README', 'CHANGELOG', 'DOC', 'NOTE')),
    title            text        not null,
    frontmatter      jsonb       not null default '{}'::jsonb,
    tags             text[]      not null default '{}',
    last_commit      text        not null,
    last_changed_at  timestamptz not null,
    last_author      text        not null,
    commits_behind   integer     not null default 0 check (commits_behind >= 0),
    constraint document_path_unique unique (snapshot_id, path)
);

-- one chunk per heading section; the embedding stays null until the embedding job fills it
create table chunk (
    id            bigint generated always as identity primary key,
    document_id   bigint  not null references document (id) on delete cascade,
    position      integer not null,
    heading_path  text[]  not null,
    anchor        text    not null,
    text          text    not null,
    content_hash  text    not null,
    embedding     vector,
    tsv           tsvector generated always as (to_tsvector('german', text) || to_tsvector('english', text)) stored,
    constraint chunk_position_unique unique (document_id, position)
);

create index chunk_tsv on chunk using gin (tsv);
-- finds an embedding to reuse for an unchanged section
create index chunk_hash_embedded on chunk (content_hash) where embedding is not null;

-- a wikilink as written; target_path is set when the link resolves to exactly one note (basis for backlinks)
create table doc_link (
    id           bigint generated always as identity primary key,
    document_id  bigint  not null references document (id) on delete cascade,
    position     integer not null,
    target       text    not null,
    heading      text,
    alias        text,
    embed        boolean not null,
    status       text    not null check (status in ('RESOLVED', 'AMBIGUOUS', 'DEAD')),
    target_path  text,
    constraint doc_link_resolved check ((status = 'RESOLVED') = (target_path is not null))
);

create index doc_link_document on doc_link (document_id);
create index doc_link_target on doc_link (target_path) where target_path is not null;
