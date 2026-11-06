create table proposal (
    id              bigserial primary key,
    author_id       bigint not null references app_user(id) on delete cascade,
    path            text not null,
    branch          text not null unique,
    base_commit     char(64) not null,
    proposal_commit char(64) not null,
    origin          text not null,
    created_at      timestamptz not null default now()
);

create index proposal_author_created_idx on proposal(author_id, created_at desc);
