-- The GitLab connection of an account. The PAT is stored only encrypted (AES-256-GCM, key id for rotation).
-- Removing the PAT (disconnect, deactivation, 90 days without sign-in) clears every GitLab column and keeps the row.
-- Scopes and expiry are null when GitLab does not tell them (403 on personal_access_tokens/self).
create table gitlab_connection (
    user_id         bigint primary key references app_user (id) on delete cascade,
    gitlab_user_id  bigint,
    gitlab_username text,
    gitlab_name     text,
    pat_cipher      bytea,
    pat_nonce       bytea,
    key_id          text,
    scopes          text[],
    expires_at      date,
    can_propose     boolean,
    connected_at    timestamptz,
    updated_at      timestamptz not null,
    constraint gitlab_connection_complete check (
        (pat_cipher is null and pat_nonce is null and key_id is null and gitlab_user_id is null
            and gitlab_username is null and gitlab_name is null and scopes is null and expires_at is null
            and can_propose is null and connected_at is null)
        or (pat_cipher is not null and pat_nonce is not null and key_id is not null and gitlab_user_id is not null
            and gitlab_username is not null and gitlab_name is not null and can_propose is not null
            and connected_at is not null))
);

-- Each GitLab account belongs to at most one account.
create unique index gitlab_connection_gitlab_user_uq on gitlab_connection (gitlab_user_id)
    where gitlab_user_id is not null;

-- Set by an administrator when the GitLab email differs from the account email.
alter table app_user add column gitlab_username text;
