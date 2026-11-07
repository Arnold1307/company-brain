-- Every source an assistant answer was generated from (search hits and page context), cited or not.
create table chat_message_source (
    message_id bigint not null references chat_message(id) on delete cascade,
    source_id bigint not null references source(id),
    primary key (message_id, source_id)
);
