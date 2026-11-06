package dev.openbrain.ingestion;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.platform.events.ChangesRecorded;
import dev.openbrain.platform.events.RecordedChange;
import dev.openbrain.drift.application.CheckDrift;
import dev.openbrain.drift.application.DailyDriftCheckBudget;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

class CheckDriftIT extends SyncTestBase {

    @Autowired CheckDrift checkDrift;
    @Autowired DailyDriftCheckBudget budget;
    @Autowired AccessScopeResolver scopes;

    @BeforeEach
    void cleanDriftState() {
        jdbc.update("delete from drift_pending_change");
        jdbc.update("delete from drift_bundle");
        jdbc.update("delete from drift_check_budget");
    }

    @Test
    void pushesAreBundledForFiveMinutesAndPersisted() {
        RecordedChange first = change(101, "Erste Änderung");
        RecordedChange second = change(102, "Zweite Änderung");
        Instant started = Instant.now();

        checkDrift.enqueue(new ChangesRecorded(shop, List.of(first), false));
        checkDrift.enqueue(new ChangesRecorded(shop, List.of(second), false));

        assertThat(jdbc.queryForObject("select count(*) from job where type = 'drift-check' and status = 'QUEUED'", Long.class))
                .isEqualTo(1L);
        assertThat(jdbc.queryForObject("select count(*) from drift_pending_change", Long.class)).isEqualTo(2L);
        OffsetDateTime due = java.util.Objects.requireNonNull(jdbc.queryForObject(
                "select not_before from job where type = 'drift-check'", OffsetDateTime.class));
        assertThat(due.toInstant()).isAfterOrEqualTo(started.plusSeconds(295));
    }

    @Test
    void backgroundScopeContainsOnlyConfiguredProjectAndVaultPair() {
        var scope = scopes.forBackgroundDrift(shop, vault);
        assertThat(scope.canRead(shop)).isTrue();
        assertThat(scope.canRead(vault)).isTrue();
        assertThat(scope.canRead(new SourceId(999_999))).isFalse();
        assertThat(scope.readable()).containsExactlyInAnyOrder(shop, vault);
    }

    @Test
    void budgetStopsAtConfiguredDailyLimit() {
        int limit = 200;
        for (int i = 0; i < limit; i++) assertThat(budget.tryConsume()).isTrue();
        assertThat(budget.tryConsume()).isFalse();
        assertThat(budget.exhaustedToday()).isTrue();
    }

    private RecordedChange change(long id, String text) {
        return new RecordedChange(id, shop, "CHANGELOG", RefKind.DEVELOP, "abc123", "CHANGELOG.md", text,
                "ADDED", false, false);
    }
}
