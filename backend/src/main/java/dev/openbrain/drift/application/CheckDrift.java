package dev.openbrain.drift.application;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.SetupRequiredException;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.adapter.out.DriftPendingRepository;
import dev.openbrain.drift.adapter.out.FindingJdbcRepository;
import dev.openbrain.drift.application.port.DriftAnalyzer;
import dev.openbrain.drift.domain.DriftVerdict;
import dev.openbrain.drift.domain.Evidence;
import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.Fingerprint;
import dev.openbrain.drift.domain.Quote;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.platform.ai.AiUnavailableException;
import dev.openbrain.platform.events.ChangesRecorded;
import dev.openbrain.platform.events.RecordedChange;
import dev.openbrain.platform.jobs.JobQueue;
import dev.openbrain.platform.jobs.RetryLater;
import io.micrometer.core.instrument.MeterRegistry;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Bundles recorded changes, then checks them with deterministic evidence validation and a persistent daily budget.
 * Each change is checked in its own transaction that locks its pending row: a change that was checked stays saved and
 * charged even when a later change of the same job runs into the daily limit or an AI outage.
 */
@Service
public class CheckDrift {
    public static final String JOB_TYPE = "drift-check";
    static final Duration AI_RETRY = Duration.ofMinutes(10);

    private enum Outcome { DONE, SKIPPED, DISCARDED, BUDGET_EXHAUSTED, AI_UNAVAILABLE, NICHT_PRUEFBAR }

    private final CatalogHolder catalogHolder;
    private final DriftPendingRepository pending;
    private final JobQueue jobs;
    private final FindCandidates candidates;
    private final DriftAnalyzer analyzer;
    private final DailyDriftCheckBudget budget;
    private final AccessScopeResolver scopes;
    private final UpsertFinding upsert;
    private final FindingJdbcRepository findings;
    private final MeterRegistry metrics;
    private final Clock clock;
    private final TransactionTemplate perChange;
    private final TransactionTemplate ownTransaction;

    public CheckDrift(CatalogHolder catalogHolder, DriftPendingRepository pending, JobQueue jobs, FindCandidates candidates,
            DriftAnalyzer analyzer, DailyDriftCheckBudget budget, AccessScopeResolver scopes, UpsertFinding upsert,
            FindingJdbcRepository findings, MeterRegistry metrics, Clock clock, PlatformTransactionManager transactions) {
        this.catalogHolder = catalogHolder;
        this.pending = pending;
        this.jobs = jobs;
        this.candidates = candidates;
        this.analyzer = analyzer;
        this.budget = budget;
        this.scopes = scopes;
        this.upsert = upsert;
        this.findings = findings;
        this.metrics = metrics;
        this.clock = clock;
        this.perChange = new TransactionTemplate(transactions);
        this.ownTransaction = new TransactionTemplate(transactions);
        this.ownTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Queues the changes whose content differs from their last completed check; unchanged ones cost nothing. */
    @Transactional
    public void enqueue(ChangesRecorded event) {
        List<RecordedChange> changed = event.changes().stream()
                .filter(change -> !pending.checkedUnchanged(change.id(), contentHash(change)))
                .toList();
        if (changed.isEmpty()) return;
        pending.add(changed, event.baseline());
        schedule(event.source(), event.baseline());
    }

    /** Deliberately not transactional: every change gets its own transaction, see {@link #checkOne}. */
    public void process(DriftCheckJob job) {
        SourceId source = job.source();
        var catalog = catalogHolder.current().orElse(null);
        if (catalog == null) {
            markPendingChangesNotSearchable(source);
            return;
        }
        SourceId vault = catalog.vault().id();
        @Nullable AccessScope scope;
        try {
            scope = source.equals(vault) ? null : scopes.forBackgroundDrift(source, vault);
        } catch (IllegalArgumentException | SetupRequiredException notSearchable) {
            // The project or the vault is no longer configured, so nothing can be searched. Its changes are not checked:
            // their findings stay open with the check state NICHT_PRUEFBAR and no retry loops on this job.
            markPendingChangesNotSearchable(source);
            return;
        }
        for (long id : pending.pendingIds(source)) {
            Outcome outcome = Objects.requireNonNull(perChange.execute(status -> checkOne(id, scope)));
            switch (outcome) {
                case BUDGET_EXHAUSTED -> throw new RetryLater(budget.retryAt());
                case AI_UNAVAILABLE -> throw new RetryLater(clock.instant().plus(AI_RETRY));
                case DISCARDED -> metrics.counter("drift.findings.discarded").increment();
                case NICHT_PRUEFBAR -> metrics.counter("drift.changes.uncheckable").increment();
                case DONE, SKIPPED -> { }
            }
        }
        pending.clearBundleIfEmpty(source);
    }

    private Outcome checkOne(long id, @Nullable AccessScope scope) {
        Optional<DriftPendingRepository.Locked> locked = pending.lock(id);
        if (locked.isEmpty()) return Outcome.SKIPPED;
        RecordedChange change = locked.get().change();
        String hash = contentHash(change);
        if (pending.checkedUnchanged(id, hash)) {
            pending.remove(id);
            return Outcome.DONE;
        }
        if (change.kind().equals("VAULT")) {
            // A new vault state: the open findings are checked again against it.
            pending.markChecked(change, hash, clock.instant());
            for (SourceId project : pending.requeueOpenFindings()) schedule(project, false);
            pending.remove(id);
            return Outcome.DONE;
        }
        ChangeSubject subject = new ChangeSubject(change.id(), change.source(), change.kind(), change.ref(),
                change.commit(), change.path(), change.text(), change.category(), false);
        CandidateSet candidateSet = candidates.forChange(Objects.requireNonNull(scope), subject);
        if (change.baseline() && !candidateSet.mapped()) {
            pending.remove(id);
            return Outcome.SKIPPED;
        }
        if (candidateSet.searchedSource() == null) {
            // Nothing could be searched (no catalog, no readable source, project unknown). No model call, and no
            // finding may be resolved on that basis. The change is not marked as checked, so its next recording is checked.
            markNotSearchable(id);
            return Outcome.NICHT_PRUEFBAR;
        }
        if (!locked.get().charged()) {
            // Own transaction: the budget row is not held while the model answers, and a counted check stays counted.
            if (!Boolean.TRUE.equals(ownTransaction.execute(status -> budget.tryConsume()))) {
                return Outcome.BUDGET_EXHAUSTED;
            }
            pending.markCharged(id);
        }
        DriftVerdict verdict;
        try {
            verdict = analyzer.compare(subject.withMapped(candidateSet.mapped()), candidateSet);
        } catch (AiUnavailableException unavailable) {
            // Commits the charge; the change stays pending and is not charged again.
            return Outcome.AI_UNAVAILABLE;
        }
        pending.markChecked(change, hash, clock.instant());
        pending.remove(id);
        findings.markCheckedForChange(change.id());
        if (verdict.evidenceRejected()) return Outcome.DISCARDED;
        if (verdict.finding()) {
            persist(change, verdict);
        } else {
            findings.resolveForChange(change.id());
        }
        return Outcome.DONE;
    }

    /**
     * Marks the open findings of a change as not checkable and parks the change without checking it: the next vault
     * state queues it again, so the finding is checked once its source is searchable.
     */
    private void markNotSearchable(long pendingId) {
        pending.lock(pendingId).ifPresent(locked -> {
            findings.markUncheckableForChange(locked.change().id());
            pending.park(locked.change(), clock.instant());
        });
        pending.remove(pendingId);
    }

    private void markPendingChangesNotSearchable(SourceId source) {
        for (long id : pending.pendingIds(source)) {
            perChange.executeWithoutResult(status -> markNotSearchable(id));
        }
        pending.clearBundleIfEmpty(source);
    }

    private void schedule(SourceId source, boolean baseline) {
        DriftPendingRepository.Bundle bundle = pending.bundle(source, clock.instant());
        String key = source.value() + ":" + bundle.started().toEpochMilli();
        jobs.enqueue(JOB_TYPE, key, new DriftCheckJob(source), bundle.ends(), baseline ? 0 : 10);
        if (!baseline) jobs.promote(JOB_TYPE, key, 10);
    }

    /**
     * What the analysis depends on. Ref, commit and live stage are left out: the same entry is recorded by the develop
     * and the live sync, and its commit moves with every edit of the changelog.
     */
    static String contentHash(RecordedChange change) {
        String value = String.join("\u0000", change.kind(), change.path(), change.category(), change.text());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private void persist(RecordedChange change, DriftVerdict verdict) {
        Set<SourceId> sources = new HashSet<>();
        sources.add(change.source());
        List<Evidence> evidence = new ArrayList<>();
        evidence.addAll(verdict.quotes());
        evidence.addAll(verdict.searchedAreas());
        verdict.quotes().forEach(quote -> sources.add(quote.source()));
        verdict.searchedAreas().forEach(area -> sources.add(area.source()));
        var type = Objects.requireNonNull(verdict.type());
        Fingerprint fingerprint = Fingerprint.of(type, sources, verdict.quotes().stream().map(Quote::text).toList());
        upsert.upsertSystem(new NewFinding(type, sources, fingerprint,
                change.baseline() ? FindingOrigin.BESTAND : FindingOrigin.NEU,
                verdict.title(), verdict.text(), evidence, change.id()));
    }
}
