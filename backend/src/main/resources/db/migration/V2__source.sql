-- A source is the vault or a project from the central configuration. Rows are never deleted: a source that
-- disappears from the configuration is set inactive and drops out of every access scope.
create table source (
    id                bigserial primary key,
    kind              text        not null check (kind in ('VAULT', 'PROJECT')),
    gitlab_path       text        not null unique,
    gitlab_project_id bigint,
    display_name      text        not null,
    config            jsonb       not null default '{}'::jsonb,
    active            boolean     not null default true,
    created_at        timestamptz not null default now(),
    updated_at        timestamptz not null default now()
);

create index source_active_idx on source (active);
