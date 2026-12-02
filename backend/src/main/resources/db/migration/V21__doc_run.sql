create table doc_run (
    id             bigint generated always as identity primary key,
    source_id      bigint      not null references source (id) on delete cascade,
    template       text        not null check (template in ('SPEC', 'TECH_DOCS', 'CHANGE_EXPLAINER')),
    target_kind    text        not null,
    target_folder  text        not null,
    commit_sha     text,
    base_run_id    bigint      references doc_run (id) on delete set null,
    status         text        not null check (status in ('QUEUED', 'RUNNING', 'DONE', 'FAILED')),
    error          text,
    masked_secrets integer     not null default 0,
    created_by     bigint      not null references app_user (id) on delete cascade,
    created_at     timestamptz not null,
    finished_at    timestamptz
);

create index idx_doc_run_source_template_created
    on doc_run (source_id, template, created_at desc, id desc);

create table doc_run_file (
    run_id       bigint not null references doc_run (id) on delete cascade,
    path         text   not null,
    content      text   not null,
    content_hash text   not null,
    source_paths text[] not null default '{}',
    primary key (run_id, path)
);

create table doc_summary (
    content_hash text        primary key,
    model        text        not null,
    summary      jsonb       not null,
    created_at   timestamptz not null
);

create table docgen_daily_usage (
    usage_date      date    primary key,
    files_processed integer not null default 0
);
