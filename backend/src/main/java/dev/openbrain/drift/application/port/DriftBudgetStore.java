package dev.openbrain.drift.application.port;

import java.time.LocalDate;

/** Atomic persistence boundary for the per-UTC-day drift analysis limit. */
public interface DriftBudgetStore {
    boolean increment(LocalDate utcDay, int limit);
    int used(LocalDate utcDay);
}
