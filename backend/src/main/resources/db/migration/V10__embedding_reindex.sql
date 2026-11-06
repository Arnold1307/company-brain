alter table chunk add column pending_embedding vector;
alter table chunk add column embedding_model text;
alter table chunk add column pending_embedding_model text;
create table embedding_state (
    singleton boolean primary key default true check (singleton),
    active_model text,
    active_dimensions integer,
    target_model text not null,
    target_dimensions integer not null check (target_dimensions > 0),
    rebuilding boolean not null default true
);
