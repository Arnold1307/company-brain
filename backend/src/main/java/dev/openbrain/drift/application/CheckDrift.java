package dev.openbrain.drift.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.adapter.out.DriftPendingRepository;
import dev.openbrain.drift.adapter.out.FindingJdbcRepository;
import dev.openbrain.drift.application.port.DriftAnalyzer;
import dev.openbrain.drift.domain.DriftVerdict;
import dev.openbrain.drift.domain.Evidence;
import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.Fingerprint;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.platform.ai.AiUnavailableException;
import dev.openbrain.platform.events.ChangesRecorded;
import dev.openbrain.platform.events.RecordedChange;
import dev.openbrain.platform.jobs.JobQueue;
import dev.openbrain.platform.jobs.RetryLater;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Bundles recorded changes, then checks them with deterministic evidence validation and a persistent daily budget. */
@Service
public class CheckDrift {
    public static final String JOB_TYPE = "drift-check";

    private final Catalog catalog;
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

    public CheckDrift(Catalog catalog, DriftPendingRepository pending, JobQueue jobs, FindCandidates candidates,
            DriftAnalyzer analyzer, DailyDriftCheckBudget budget, AccessScopeResolver scopes, UpsertFinding upsert,
            FindingJdbcRepository findings, MeterRegistry metrics, Clock clock) {
        this.catalog = catalog;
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
    }

    @Transactional
    public void enqueue(ChangesRecorded event) {
        if (event.changes().isEmpty()) return;
        DriftPendingRepository.Bundle bundle = pending.add(event, clock.instant());
        String key = event.source().value() + ":" + bundle.started().toEpochMilli();
        jobs.enqueue(JOB_TYPE, key, new DriftCheckJob(event.source()), bundle.ends(), event.baseline() ? 0 : 10);
        if (!event.baseline()) jobs.promote(JOB_TYPE, key, 10);
    }

    @Transactional
    public void process(DriftCheckJob job) {
        SourceId source = job.source();
        SourceId vault = catalog.vault().id();
        AccessScope scope = scopes.forBackgroundDrift(source, vault);
        for (RecordedChange change : pending.pending(source)) {
            if (change.kind().equals("VAULT")) {
                pending.remove(change.id());
                continue;
            }
            CandidateSet candidateSet = candidates.forChange(scope, new ChangeSubject(change.id(), change.source(),
                    change.kind(), change.ref(), change.commit(), change.path(), change.text(), change.category(), false));
            if (change.kind().equals("CHANGELOG") && change.category().equals("FIXED")) {
                // The analyzer's type allowlist keeps fixed entries to contradiction checks only.
            }
            if (change.baseline() && !candidateSet.mapped()) {
                pending.remove(change.id());
                continue;
            }
            if (!pending.charged(change.id())) {
                if (!budget.tryConsume()) throw new RetryLater(budget.retryAt());
                pending.markCharged(change.id());
            }
            DriftVerdict verdict;
            try {
                verdict = analyzer.compare(new ChangeSubject(change.id(), change.source(), change.kind(), change.ref(),
                        change.commit(), change.path(), change.text(), change.category(), candidateSet.mapped()),
                        candidateSet.candidates());
            } catch (AiUnavailableException unavailable) {
                throw new RetryLater(clock.instant().plus(Duration.ofMinutes(10)));
            }
            if (verdict.evidenceRejected()) {
                metrics.counter("drift.findings.discarded").increment();
                pending.remove(change.id());
                continue;
            }
            if (verdict.finding()) {
                persist(change, verdict);
            } else {
                findings.resolveForChange(change.id());
            }
            pending.remove(change.id());
        }
        pending.clearBundleIfEmpty(source);
    }

    private void persist(RecordedChange change, DriftVerdict verdict) {
        Set<SourceId> sources = new HashSet<>();
        sources.add(change.source());
        List<Evidence> evidence = new ArrayList<>();
        evidence.addAll(verdict.quotes());
        evidence.addAll(verdict.searchedAreas());
        verdict.quotes().forEach(quote -> sources.add(quote.source()));
        verdict.searchedAreas().forEach(area -> sources.add(area.source()));
        var type = java.util.Objects.requireNonNull(verdict.type());
        Fingerprint fingerprint = Fingerprint.of(type, sources,
                verdict.quotes().stream().map(dev.openbrain.drift.domain.Quote::text).toList());
        upsert.upsertSystem(new NewFinding(type, sources, fingerprint,
                change.baseline() ? FindingOrigin.BESTAND : FindingOrigin.NEU,
                verdict.title(), verdict.text(), evidence, change.id()));
    }
}
