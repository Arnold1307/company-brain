create table drift_check_budget (
    budget_day date primary key,
    checks_used integer not null check (checks_used >= 0)
);

create table drift_pending_change (
    change_id bigint primary key,
    source_id bigint not null references source(id) on delete cascade,
    payload jsonb not null,
    priority integer not null,
    budget_charged boolean not null default false,
    created_at timestamptz not null default now()
);
create index drift_pending_change_source_priority_idx
    on drift_pending_change(source_id, priority desc, created_at, change_id);

create table drift_bundle (
    source_id bigint primary key references source(id) on delete cascade,
    window_started timestamptz not null,
    window_ends timestamptz not null
);
