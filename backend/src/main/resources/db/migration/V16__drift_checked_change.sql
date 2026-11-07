-- Content hash of the last completed drift check per change (change_entry is unique per source, kind and key).
-- An unchanged change is not sent to the model again; the payload lets a vault change queue an open finding's
-- change for a recheck.
create table drift_checked_change (
    change_id bigint primary key references change_entry(id) on delete cascade,
    source_id bigint not null references source(id) on delete cascade,
    content_hash text not null,
    payload jsonb not null,
    checked_at timestamptz not null
);
