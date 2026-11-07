-- Set when secret masking changed the chunk text at sync time; the embedding status warns about it.
alter table chunk add column secret_masked boolean not null default false;
