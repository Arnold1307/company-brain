-- The job queue (sync, drift checks, notifications). One row per job; (type, idempotency_key) makes a job unique,
-- so enqueuing the same work twice, even after it finished, does nothing.
-- Workers claim with FOR UPDATE SKIP LOCKED. A job that stays RUNNING after a crash is re-queued at startup.
create table job (
    id              bigint generated always as identity primary key,
    type            text        not null,
    idempotency_key text        not null,
    payload         jsonb       not null,
    status          text        not null default 'QUEUED' check (status in ('QUEUED', 'RUNNING', 'DONE', 'FAILED')),
    priority        integer     not null default 0,
    attempts        integer     not null default 0,
    not_before      timestamptz not null,
    last_error      text,
    started_at      timestamptz,
    created_at      timestamptz not null,
    updated_at      timestamptz not null,
    constraint job_idempotency unique (type, idempotency_key)
);

-- the claim query: due queued jobs, highest priority first
create index job_claim on job (priority desc, not_before, id) where status = 'QUEUED';
