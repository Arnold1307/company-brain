create table personal_mcp_token (
    id bigserial primary key,
    user_id bigint not null references app_user(id) on delete cascade,
    token_hash text not null unique,
    name text not null,
    created_at timestamptz not null,
    expires_at timestamptz not null,
    revoked_at timestamptz
);

create index personal_mcp_token_user_idx on personal_mcp_token(user_id);
