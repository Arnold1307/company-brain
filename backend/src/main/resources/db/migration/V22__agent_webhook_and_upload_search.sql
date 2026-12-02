-- Ergänzt Agenten-Webhooks (verschlüsseltes HMAC-Secret) und durchsuchbare Chunks für Ad-hoc-Uploads (inkl. PDF-Text).
alter table agent_definition
    add column webhook_secret_enc text;

create table upload_chunk (
    id        bigserial primary key,
    upload_id bigint  not null references upload (id) on delete cascade,
    owner_id  bigint  not null references app_user (id) on delete cascade,
    position  integer not null,
    content   text    not null,
    tsv       tsvector generated always as (to_tsvector('german', content)) stored
);

create index upload_chunk_tsv_idx on upload_chunk using gin (tsv);
create index upload_chunk_owner_upload on upload_chunk (owner_id, upload_id, position);
