package dev.openbrain.drift;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.AuthSettings;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.GitLabSettings;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.drift.application.DailyDriftCheckBudget;
import dev.openbrain.drift.application.port.DriftBudgetStore;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DailyDriftCheckBudgetTest {

    @Test
    void limitIsPerUtcDayAndNeverOvershoots() {
        var store = new MemoryBudget();
        var clock = Clock.fixed(Instant.parse("2026-11-06T23:59:00Z"), ZoneOffset.UTC);
        var budget = new DailyDriftCheckBudget(store, 2, clock);

        assertThat(budget.tryConsume()).isTrue();
        assertThat(budget.tryConsume()).isTrue();
        assertThat(budget.tryConsume()).isFalse();
        assertThat(budget.exhaustedToday()).isTrue();

        var nextDay = new DailyDriftCheckBudget(store, 2,
                Clock.fixed(Instant.parse("2026-11-07T00:00:00Z"), ZoneOffset.UTC));
        assertThat(nextDay.tryConsume()).isTrue();
        assertThat(nextDay.exhaustedToday()).isFalse();
    }

    @Test
    void retryTimeIsNextUtcMidnight() {
        var budget = new DailyDriftCheckBudget(new MemoryBudget(), 1,
                Clock.fixed(Instant.parse("2026-11-06T10:15:00Z"), ZoneOffset.UTC));
        assertThat(budget.retryAt()).isEqualTo(Instant.parse("2026-11-07T00:00:00Z"));
    }

    @Test
    void statusPageShowsTheReachedLimit() {
        var clock = Clock.fixed(Instant.parse("2026-11-06T10:15:00Z"), ZoneOffset.UTC);
        var budget = new DailyDriftCheckBudget(new MemoryBudget(), 1, clock);
        var status = new dev.openbrain.drift.application.DriftStatusContributor(budget);
        assertThat(status.notes()).isEmpty();
        budget.tryConsume();
        assertThat(status.notes()).singleElement()
                .satisfies(note -> assertThat(note.message()).contains("Tageslimit erreicht"));
    }

    private static final class MemoryBudget implements DriftBudgetStore {
        private final Map<String, Integer> days = new java.util.HashMap<>();

        @Override public synchronized boolean increment(java.time.LocalDate utcDay, int limit) {
            String day = utcDay.toString();
            int used = days.getOrDefault(day, 0);
            if (used >= limit) return false;
            days.put(day, used + 1);
            return true;
        }

        @Override public synchronized int used(java.time.LocalDate utcDay) { return days.getOrDefault(utcDay.toString(), 0); }
    }
}
