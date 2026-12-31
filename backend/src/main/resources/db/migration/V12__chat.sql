create table chat (
    id bigserial primary key,
    owner_id bigint not null references app_user(id) on delete cascade,
    created_at timestamptz not null default now()
);

create table chat_message (
    id bigserial primary key,
    chat_id bigint not null references chat(id) on delete cascade,
    role varchar(16) not null check (role in ('user', 'assistant')),
    text text not null,
    mode varchar(16) not null check (mode in ('FRAGE', 'FEHLER', 'IDEEN')),
    created_at timestamptz not null default now()
);
create index chat_message_chat on chat_message(chat_id, id);

create table chat_citation (
    message_id bigint not null references chat_message(id) on delete cascade,
    citation_id varchar(16) not null,
    source_id bigint not null references source(id),
    path text not null,
    anchor text not null,
    ref varchar(16) not null,
    commit_sha varchar(64) not null,
    not_live boolean not null,
    primary key (message_id, citation_id)
);
