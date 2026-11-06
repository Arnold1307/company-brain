package dev.openbrain.drift.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.drift.application.port.DriftBudgetStore;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import dev.openbrain.platform.StatusContributor;
import dev.openbrain.platform.StatusNote;
import java.util.List;

/** DB-backed daily check budget. All day boundaries are UTC and the store enforces the limit atomically. */
@Service
public final class DailyDriftCheckBudget implements StatusContributor {
    private final DriftBudgetStore store;
    private final int limit;
    private final Clock clock;

    @Autowired
    public DailyDriftCheckBudget(DriftBudgetStore store, Catalog catalog, Clock clock) {
        this(store, catalog.ai().dailyDriftCheckLimit(), clock);
    }

    public DailyDriftCheckBudget(DriftBudgetStore store, int limit, Clock clock) {
        this.store = store;
        this.limit = Math.max(0, limit);
        this.clock = clock;
    }

    public boolean tryConsume() { return store.increment(today(), limit); }
    public int usedToday() { return store.used(today()); }
    public boolean exhaustedToday() { return limit == 0 || usedToday() >= limit; }

    @Override public List<StatusNote> notes() {
        return exhaustedToday()
                ? List.of(new StatusNote(null, "Drift-Prüfung", "Tageslimit erreicht; Prüfungen werden morgen fortgesetzt"))
                : List.of();
    }

    public Instant retryAt() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC)).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private LocalDate today() { return LocalDate.now(clock.withZone(ZoneOffset.UTC)); }
}
