-- Own accounts. Emails are stored normalized (trimmed, lower case). Passwords only as Argon2id hash.
create table app_user (
    id                  bigserial primary key,
    email               text        not null,
    name                text        not null,
    password_hash       text,
    role                text        not null check (role in ('USER', 'ADMIN')),
    status              text        not null check (status in ('INVITED', 'ACTIVE', 'DEACTIVATED')),
    failed_attempts     integer     not null default 0,
    locked_until        timestamptz,
    password_changed_at timestamptz,
    created_at          timestamptz not null,
    updated_at          timestamptz not null,
    constraint app_user_email_uq unique (email)
);

-- One-time links for invitation and password reset. Only the SHA-256 hash of the token is stored.
create table user_token (
    id         bigserial primary key,
    user_id    bigint      not null references app_user (id) on delete cascade,
    token_hash text        not null unique,
    purpose    text        not null check (purpose in ('INVITE', 'RESET')),
    expires_at timestamptz not null,
    used_at    timestamptz,
    created_at timestamptz not null
);

create index user_token_user_idx on user_token (user_id);

-- Audit trail: kind, account, actor, time. Never passwords, tokens or the email typed at a failed sign-in.
create table auth_event (
    id          bigserial primary key,
    kind        text        not null,
    user_id     bigint references app_user (id) on delete set null,
    actor_id    bigint references app_user (id) on delete set null,
    occurred_at timestamptz not null
);

create index auth_event_user_idx on auth_event (user_id, occurred_at);

-- Spring Session JDBC (schema of spring-session-jdbc 4.1 for PostgreSQL). PRINCIPAL_NAME holds the account id.
create table spring_session (
    primary_id            char(36)     not null,
    session_id            char(36)     not null,
    creation_time         bigint       not null,
    last_access_time      bigint       not null,
    max_inactive_interval int          not null,
    expiry_time           bigint       not null,
    principal_name        varchar(100),
    constraint spring_session_pk primary key (primary_id)
);

create unique index spring_session_ix1 on spring_session (session_id);
create index spring_session_ix2 on spring_session (expiry_time);
create index spring_session_ix3 on spring_session (principal_name);

create table spring_session_attributes (
    session_primary_id char(36)     not null,
    attribute_name     varchar(200) not null,
    attribute_bytes    bytea        not null,
    constraint spring_session_attributes_pk primary key (session_primary_id, attribute_name),
    constraint spring_session_attributes_fk foreign key (session_primary_id)
        references spring_session (primary_id) on delete cascade
);
