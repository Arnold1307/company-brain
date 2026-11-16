-- Plan 5, Task 2: Kontext-Zirkel, Ad-hoc-Uploads, Agenten und persönliche MCP-Tokens aus contextchat.
-- Alle Nutzerobjekte hängen an owner_id (app_user.id) und sind pro Nutzer isoliert.
-- Keine Migration aus contextchat-Altdaten (ADR-003: sauberer Neustart).
-- Geheimnisse (MCP-Tokens) liegen nur verschlüsselt vor (TokenCipher), nie im Zirkel-Payload.

-- Kontext-Zirkel: benannte Sammlung von Kontext-Elementen, die der Chat einbezieht.
create table context_circle (
    id          bigserial primary key,
    owner_id    bigint      not null references app_user (id) on delete cascade,
    name        varchar(255) not null,
    description text,
    visibility  varchar(10) not null default 'private' check (visibility in ('private', 'shared')),
    created_at  timestamptz not null default now(),
    updated_at  timestamptz not null default now()
);
create index context_circle_owner on context_circle (owner_id);

-- Elemente eines Zirkels. Typabhängige Felder liegen im JSONB-Feld payload.
-- Tokens dürfen hier nicht stehen; requires_auth markiert nur, dass ein persönlicher Token nötig ist.
create table context_item (
    id            bigserial primary key,
    circle_id     bigint       not null references context_circle (id) on delete cascade,
    type          varchar(20)  not null check (type in ('skill', 'hook', 'mcp', 'prompt', 'data', 'rag')),
    name          varchar(255) not null,
    active        boolean      not null default true,
    requires_auth boolean      not null default false,
    payload       jsonb        not null default '{}'::jsonb,
    position      integer      not null default 0,
    created_at    timestamptz  not null default now()
);
create index context_item_circle on context_item (circle_id, position);

-- Vorlagen für Zirkel-Elemente; Sichtbarkeit wie beim Zirkel.
create table context_template (
    id         bigserial primary key,
    owner_id   bigint       not null references app_user (id) on delete cascade,
    type       varchar(20)  not null,
    name       varchar(255) not null,
    visibility varchar(10)  not null default 'private' check (visibility in ('private', 'shared')),
    config     jsonb        not null default '{}'::jsonb,
    created_at timestamptz  not null default now()
);
create index context_template_owner on context_template (owner_id);
create index context_template_visibility on context_template (visibility);

-- Ad-hoc-Uploads. Der Inhalt liegt in PostgreSQL (kein MinIO/SeaweedFS).
create table upload (
    id           bigserial primary key,
    owner_id     bigint       not null references app_user (id) on delete cascade,
    filename     varchar(500) not null,
    content_type varchar(200),
    size_bytes   bigint       not null check (size_bytes >= 0),
    content      bytea        not null,
    text_content text,
    chunk_count  integer      not null default 0,
    created_at   timestamptz  not null default now()
);
create index upload_owner_created on upload (owner_id, created_at desc);

-- Agenten: Schritte als JSONB, Auslöser manuell, per Cron oder per Webhook.
create table agent_definition (
    id              bigserial primary key,
    owner_id        bigint       not null references app_user (id) on delete cascade,
    name            varchar(255) not null,
    description     text,
    visibility      varchar(10)  not null default 'private' check (visibility in ('private', 'shared')),
    enabled         boolean      not null default true,
    trigger_type    varchar(20)  not null default 'MANUAL' check (trigger_type in ('MANUAL', 'CRON', 'WEBHOOK')),
    cron_expression varchar(100),
    steps           jsonb        not null default '[]'::jsonb,
    max_runtime_min integer      not null default 30 check (max_runtime_min > 0),
    webhook_token   varchar(36)  unique,
    created_at      timestamptz  not null default now(),
    updated_at      timestamptz  not null default now(),
    constraint agent_cron_needs_expression check (trigger_type <> 'CRON' or cron_expression is not null)
);
create index agent_definition_owner on agent_definition (owner_id);

create table agent_execution (
    id            bigserial primary key,
    agent_id      bigint       not null references agent_definition (id) on delete cascade,
    status        varchar(20)  not null default 'PENDING'
                  check (status in ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
    trigger_type  varchar(20)  not null check (trigger_type in ('MANUAL', 'CRON', 'WEBHOOK')),
    input         text,
    output        text,
    step_results  jsonb        not null default '[]'::jsonb,
    logs          text         not null default '',
    started_at    timestamptz  not null default now(),
    completed_at  timestamptz,
    error_message text
);
create index agent_execution_agent_started on agent_execution (agent_id, started_at desc);

-- Persönliche MCP-Tokens: je Nutzer und Name eindeutig, Token nur verschlüsselt.
create table mcp_user_token (
    id              bigserial primary key,
    owner_id        bigint       not null references app_user (id) on delete cascade,
    name            varchar(255) not null,
    mcp_url         text         not null,
    website         text,
    auth_token_enc  text         not null,
    created_at      timestamptz  not null default now(),
    updated_at      timestamptz  not null default now(),
    constraint mcp_user_token_name_uq unique (owner_id, name)
);
