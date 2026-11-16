package dev.openbrain.drift.application;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.drift.application.port.DriftBudgetStore;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.function.IntSupplier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** DB-backed daily check budget. All day boundaries are UTC and the store enforces the limit atomically. */
@Service
public final class DailyDriftCheckBudget {
    private static final int DEFAULT_LIMIT = 200;

    private final DriftBudgetStore store;
    private final IntSupplier limit;
    private final Clock clock;

    @Autowired
    public DailyDriftCheckBudget(DriftBudgetStore store, CatalogHolder catalogHolder, Clock clock) {
        this(store, () -> catalogHolder.current().map(c -> c.ai().dailyDriftCheckLimit()).orElse(DEFAULT_LIMIT), clock);
    }

    public DailyDriftCheckBudget(DriftBudgetStore store, int limit, Clock clock) {
        this(store, () -> limit, clock);
    }

    private DailyDriftCheckBudget(DriftBudgetStore store, IntSupplier limit, Clock clock) {
        this.store = store;
        this.limit = limit;
        this.clock = clock;
    }

    public boolean tryConsume() { return store.increment(today(), currentLimit()); }
    public int usedToday() { return store.used(today()); }
    public boolean exhaustedToday() { return currentLimit() == 0 || usedToday() >= currentLimit(); }

    private int currentLimit() {
        return Math.max(0, limit.getAsInt());
    }

    public Instant retryAt() {
        return LocalDate.now(clock.withZone(ZoneOffset.UTC)).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private LocalDate today() { return LocalDate.now(clock.withZone(ZoneOffset.UTC)); }
}
