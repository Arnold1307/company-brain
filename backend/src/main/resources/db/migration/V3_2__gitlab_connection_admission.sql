-- Whether the connection was admitted through the GitLab username an administrator assigned (true) or through the
-- matching email (false). Changing or removing that username ends such a connection. Null on a cleared row.
alter table gitlab_connection add column admitted_by_username boolean;

alter table gitlab_connection add constraint gitlab_connection_admission check (
    (pat_cipher is null and admitted_by_username is null) or (pat_cipher is not null and admitted_by_username is not null));
