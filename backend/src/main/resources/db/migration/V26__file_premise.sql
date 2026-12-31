create table file_premise (
    id                  bigserial primary key,
    source_id           bigint not null references source(id) on delete cascade,
    ref                 text not null check (ref in ('MAIN', 'DEVELOP', 'LIVE')),
    path                text not null,
    created_by          bigint not null references app_user(id) on delete cascade,
    created_at          timestamptz not null,
    state               text not null default 'UNCHECKABLE'
                        check (state in ('HOLDS', 'BROKEN', 'UNCHECKABLE', 'DORMANT')),
    checked_commit      text,
    checked_at          timestamptz,
    ever_held           boolean not null default false,
    last_present_commit text,
    reason              text,
    unique (source_id, ref, path)
);

create index file_premise_readable_idx on file_premise(source_id, ref);

create table file_premise_state_history (
    id          bigserial primary key,
    premise_id  bigint not null references file_premise(id) on delete cascade,
    state       text not null check (state in ('HOLDS', 'BROKEN', 'UNCHECKABLE', 'DORMANT')),
    commit_sha  text,
    checked_at  timestamptz not null,
    reason      text
);

create index file_premise_history_idx on file_premise_state_history(premise_id, id);
