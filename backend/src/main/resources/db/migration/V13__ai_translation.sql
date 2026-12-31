create table translation_cache (
    content_hash char(64) not null,
    prompt_version varchar(120) not null,
    translation text not null,
    generated_at timestamptz not null default now(),
    primary key (content_hash, prompt_version)
);
