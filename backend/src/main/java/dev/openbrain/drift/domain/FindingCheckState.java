package dev.openbrain.drift.domain;

/** Whether a finding's last check could search the vault. Independent of {@link FindingStatus}. */
public enum FindingCheckState {
    /** The check searched the vault and the model decided. */
    GEPRUEFT,
    /** Nothing could be searched, so the finding is neither confirmed nor resolved. */
    NICHT_PRUEFBAR
}
