-- Persistent onboarding choices. The GitLab PAT remains exclusively in the encrypted connection table.
create table user_settings (
    user_id         bigint primary key references app_user(id) on delete cascade,
    onboarding_step smallint not null default 1 check (onboarding_step between 1 and 5),
    onboarding_done boolean not null default false,
    work_style      text not null default 'BUSINESS' check (work_style in ('BUSINESS', 'DEVELOPMENT', 'LEAD')),
    uses_obsidian   boolean not null default false,
    notify_by_email boolean not null default false
);
