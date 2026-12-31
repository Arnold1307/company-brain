package dev.openbrain.drift.application;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.adapter.out.DriftPendingRepository;
import dev.openbrain.drift.adapter.out.FindingJdbcRepository;
import dev.openbrain.drift.application.port.DriftAnalyzer;
import dev.openbrain.drift.application.port.DriftBudgetStore;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.platform.events.RecordedChange;
import dev.openbrain.platform.jobs.JobQueue;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;

class CheckDriftTest {

    @Test
    void missingCatalogMarksPendingChangesUncheckableWithoutSearching() {
        SourceId source = new SourceId(42);
        CatalogHolder catalog = new CatalogHolder(Optional::empty, ignored -> {});
        DriftPendingRepository pending = mock(DriftPendingRepository.class);
        when(pending.pendingIds(source)).thenReturn(List.of(7L));
        RecordedChange change = new RecordedChange(
                7L, source, "CHANGELOG", RefKind.DEVELOP, "a".repeat(40), "CHANGELOG.md", "Text", "DOC", false, false);
        when(pending.lock(7L)).thenReturn(Optional.of(new DriftPendingRepository.Locked(change, false)));
        PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any(TransactionDefinition.class))).thenReturn(mock(TransactionStatus.class));
        FindCandidates candidates = mock(FindCandidates.class);
        DriftAnalyzer analyzer = mock(DriftAnalyzer.class);
        AccessScopeResolver scopes = mock(AccessScopeResolver.class);
        UpsertFinding upsert = mock(UpsertFinding.class);
        FindingJdbcRepository findings = mock(FindingJdbcRepository.class);

        CheckDrift check = new CheckDrift(
                catalog,
                pending,
                mock(JobQueue.class),
                candidates,
                analyzer,
                new DailyDriftCheckBudget(mock(DriftBudgetStore.class), 10, Clock.systemUTC()),
                scopes,
                upsert,
                findings,
                new SimpleMeterRegistry(),
                Clock.systemUTC(),
                transactions);

        assertThatCode(() -> check.process(new DriftCheckJob(source))).doesNotThrowAnyException();

        verify(pending).remove(7L);
        verify(pending).clearBundleIfEmpty(source);
        verify(findings).markUncheckableForChange(7L);
        verifyNoInteractions(candidates, analyzer, scopes, upsert);
    }
}
