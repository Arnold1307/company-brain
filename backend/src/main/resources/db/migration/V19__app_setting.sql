-- Persistent runtime settings; secret values are AES-GCM encrypted with TokenCipher.
create table app_setting (
    key text primary key,
    value text not null,
    encrypted boolean not null,
    updated_at timestamptz not null default now()
);
