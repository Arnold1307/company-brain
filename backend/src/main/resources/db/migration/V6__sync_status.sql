-- What the last sync of a source and ref did, for the status page. The snapshot itself lives in source_snapshot;
-- this row says when the sync last ran, when it last succeeded, why it failed and which warnings it has.
-- error is a short text written by ingestion (never repository content or a stack trace).
create table sync_status (
    source_id       bigint      not null references source (id),
    ref             text        not null check (ref in ('MAIN', 'DEVELOP', 'LIVE')),
    last_attempt_at timestamptz not null,
    last_success_at timestamptz,
    error           text,
    warnings        text[]      not null default '{}',
    primary key (source_id, ref)
);
