-- Whether the last check of a finding's change could really search the vault.
-- GEPRUEFT: the check searched the vault and the model decided. NICHT_PRUEFBAR: nothing could be searched
-- (no catalog, no readable source, or the project is not in the catalog), so the finding stays open and is not resolved.
alter table drift_finding
    add column check_state text not null default 'GEPRUEFT' check (check_state in ('GEPRUEFT', 'NICHT_PRUEFBAR'));
