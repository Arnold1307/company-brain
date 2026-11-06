create table finding_owner (
    finding_id bigint not null references drift_finding(id) on delete cascade,
    owner text not null check (length(owner) between 1 and 100),
    primary key (finding_id, owner)
);

create index finding_owner_owner_idx on finding_owner(owner, finding_id);
