package dev.openbrain.drift;

import static org.assertj.core.api.Assertions.assertThat;

import dev.openbrain.PostgresTestBase;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.adapter.in.DriftCheckJobHandler;
import dev.openbrain.drift.adapter.out.DriftPendingRepository;
import dev.openbrain.drift.application.CheckDrift;
import dev.openbrain.drift.application.DailyDriftCheckBudget;
import dev.openbrain.drift.application.DriftCheckJob;
import dev.openbrain.drift.application.port.DriftBudgetStore;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.knowledge.DocumentInput;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.knowledge.SectionInput;
import dev.openbrain.platform.ai.AiInvalidOutputException;
import dev.openbrain.platform.ai.AiUnavailableException;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.ChatTurn;
import dev.openbrain.platform.ai.PromptRef;
import dev.openbrain.platform.events.ChangesRecorded;
import dev.openbrain.platform.events.RecordedChange;
import dev.openbrain.platform.jobs.RetryLater;
import io.micrometer.core.instrument.MeterRegistry;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

/**
 * Drift checks end to end with the real queue tables, budget, candidate search, analyzer and evidence validation. Only
 * the model and the clock are replaced. The project is mapped to the vault through a note's {@code projects} frontmatter
 * (the configured {@code vaultPaths} are removed), so a test can also run without any mapping.
 */
@Import(CheckDriftIT.Config.class)
class CheckDriftIT extends PostgresTestBase {

    private static final String NOTE = "fachlich/checkout/retoure.md";
    private static final String COMMIT = "a".repeat(40);

    @TestConfiguration
    static class Config {
        @Bean @Primary FakeChat fakeChat() { return new FakeChat(); }

        @Bean @Primary MutableClock mutableClock() { return new MutableClock(); }

        @Bean static BeanPostProcessor withoutVaultPaths() {
            return new BeanPostProcessor() {
                @Override public Object postProcessAfterInitialization(Object bean, String name) {
                    if (!(bean instanceof CatalogHolder holder)) return bean;
                    Catalog catalog = holder.require();
                    Catalog stripped = new Catalog(catalog.vault(), catalog.vaultSettings(), catalog.projects().stream()
                            .map(p -> new ProjectSource(p.ref(), p.displayName(), p.developBranch(), p.liveBranch(),
                                    p.changelog(), p.readme(), p.docs(), List.of(), p.driftIgnorePaths()))
                            .toList(), catalog.ai(), catalog.gitlab(), catalog.auth());
                    CatalogHolder wrapped = new CatalogHolder(() -> Optional.of(stripped), ignored -> {});
                    wrapped.initSilently();
                    return wrapped;
                }
            };
        }
    }

    @Autowired CheckDrift checkDrift;
    @Autowired DriftCheckJobHandler handler;
    @Autowired DailyDriftCheckBudget budget;
    @Autowired DriftBudgetStore budgetStore;
    @Autowired AccessScopeResolver scopes;
    @Autowired CatalogHolder catalogHolder;
    @Autowired KnowledgeWriter writer;
    @Autowired MeterRegistry metrics;
    @Autowired JdbcTemplate jdbc;
    @Autowired DriftPendingRepository pending;
    @Autowired JsonMapper json;
    @Autowired FakeChat ai;
    @Autowired MutableClock clock;

    SourceId shop;
    SourceId vault;
    int limit;

    @BeforeEach
    void cleanDriftState() {
        jdbc.update("delete from drift_finding");
        jdbc.update("delete from drift_pending_change");
        jdbc.update("delete from drift_bundle");
        jdbc.update("delete from drift_check_budget");
        jdbc.update("delete from change_entry");
        jdbc.update("delete from job");
        jdbc.update("delete from source_snapshot");
        jdbc.update("delete from embedding_state");
        // a fixed time of day: the test moves the clock by up to an hour and must stay on one budget day
        clock.set(LocalDate.now(ZoneOffset.UTC).atTime(10, 0).toInstant(ZoneOffset.UTC));
        ai.reset();
        shop = sourceId("shop/backend");
        vault = sourceId("wissen/company-vault");
        limit = catalogHolder.require().ai().dailyDriftCheckLimit();
    }

    @Test
    void pushesAreBundledForFiveMinutesAndPersisted() {
        Instant started = clock.instant();

        checkDrift.enqueue(recorded(change("Erste Änderung")));
        clock.plus(Duration.ofMinutes(2));
        checkDrift.enqueue(recorded(change("Zweite Änderung")));

        assertThat(jobs("QUEUED")).isEqualTo(1);
        assertThat(pendingCount()).isEqualTo(2);
        assertThat(notBefore()).isEqualTo(started.plus(Duration.ofMinutes(5)));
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
        for (int i = 0; i < limit; i++) assertThat(budget.tryConsume()).isTrue();
        assertThat(budget.tryConsume()).isFalse();
        assertThat(budget.exhaustedToday()).isTrue();
    }

    @Test
    void zeroLimitNeverConsumes() {
        LocalDate day = LocalDate.now(clock.withZone(ZoneOffset.UTC)).plusDays(3);
        assertThat(budgetStore.increment(day, 0)).isFalse();
        assertThat(budgetStore.used(day)).isZero();
    }

    @Test
    void limitReachedSavesCheckedChangesAndDefersTheRestToTheNextDay() {
        mapped();
        useBudget(limit - 2);
        checkDrift.enqueue(recorded(change("Eins"), change("Zwei"), change("Drei")));

        drain();

        assertThat(ai.calls()).isEqualTo(2);
        assertThat(findings()).isEqualTo(2);
        assertThat(pendingCount()).isEqualTo(1);
        assertThat(budget.exhaustedToday()).isTrue();
        assertThat(jobs("QUEUED")).isEqualTo(1);

        clock.set(budget.retryAt());
        drain();

        assertThat(ai.calls()).isEqualTo(3);
        assertThat(ai.subjects()).containsExactly("Eins", "Zwei", "Drei");
        assertThat(findings()).isEqualTo(3);
        assertThat(pendingCount()).isZero();
        assertThat(budget.exhaustedToday()).isFalse();
    }

    @Test
    void unchangedContentOnTheNextSyncIsNotSentToTheAiAgain() {
        mapped();
        RecordedChange change = change("Expressversand");
        checkDrift.enqueue(recorded(change));
        drain();
        checkDrift.enqueue(recorded(change));
        drain();

        assertThat(ai.calls()).isEqualTo(1);
        assertThat(pendingCount()).isZero();

        checkDrift.enqueue(recorded(withText(change, "Expressversand in 24 Stunden")));
        drain();
        assertThat(ai.calls()).isEqualTo(2);
    }

    @Test
    void invalidEvidenceIsDiscardedAndCounted() {
        mapped();
        ai.mode(FakeChat.Mode.BAD_QUOTE);
        double before = discarded();
        checkDrift.enqueue(recorded(change("Expressversand")));

        drain();

        assertThat(findings()).isZero();
        assertThat(discarded() - before).isEqualTo(1d);
        assertThat(pendingCount()).isZero();
        assertThat(jobs("DONE")).isEqualTo(1);
    }

    @Test
    void invalidModelOutputIsDiscardedAndCountedNotRescheduled() {
        mapped();
        ai.mode(FakeChat.Mode.GARBAGE);
        double before = discarded();
        checkDrift.enqueue(recorded(change("Expressversand")));

        drain();

        assertThat(findings()).isZero();
        assertThat(discarded() - before).isEqualTo(1d);
        assertThat(pendingCount()).isZero();
        assertThat(jobs("QUEUED")).isZero();
        assertThat(jobs("DONE")).isEqualTo(1);
    }

    @Test
    void aiOutageReschedulesKeepsEarlierResultsAndCountsTheCall() {
        mapped();
        ai.failFromCall(2);
        int usedBefore = budget.usedToday();
        checkDrift.enqueue(recorded(change("Eins"), change("Zwei")));

        clock.plus(Duration.ofMinutes(6));
        drainOnce();

        assertThat(findings()).isEqualTo(1);
        assertThat(pendingCount()).isEqualTo(1);
        assertThat(jobs("QUEUED")).isEqualTo(1);
        assertThat(notBefore()).isEqualTo(clock.instant().plus(Duration.ofMinutes(10)));
        assertThat(budget.usedToday() - usedBefore).isEqualTo(2);

        ai.recover();
        clock.plus(Duration.ofMinutes(10));
        drain();

        assertThat(findings()).isEqualTo(2);
        assertThat(pendingCount()).isZero();
        assertThat(budget.usedToday() - usedBefore).as("a postponed change is not charged twice").isEqualTo(2);
    }

    @Test
    void openFindingOfARetiredProjectIsNotCheckableAndNotResolved() {
        jdbc.update("insert into source (kind, gitlab_path, display_name) values ('PROJECT', 'alt/retired', 'Alt') on conflict (gitlab_path) do nothing");
        SourceId retired = sourceId("alt/retired");
        long changeId = insertChange(retired, "CHANGELOG", "CHANGELOG.md", "Altes Projekt");
        long findingId = insertOpenFindingFor(changeId, retired);

        checkDrift.enqueue(new ChangesRecorded(retired, List.of(new RecordedChange(changeId, retired, "CHANGELOG",
                RefKind.DEVELOP, COMMIT, "CHANGELOG.md", "Altes Projekt", "ADDED", false, false)), false));
        drain();

        assertThat(ai.calls()).isZero();
        assertThat(jdbc.queryForObject("select status from drift_finding where id = ?", String.class, findingId)).isEqualTo("OFFEN");
        assertThat(jdbc.queryForObject("select check_state from drift_finding where id = ?", String.class, findingId))
                .isEqualTo("NICHT_PRUEFBAR");
        assertThat(pendingCount()).isZero();
    }

    @Test
    void unsearchableChangeIsParkedAndQueuedAgainByTheNextVaultState() {
        jdbc.update("insert into source (kind, gitlab_path, display_name) values ('PROJECT', 'alt/retired', 'Alt') on conflict (gitlab_path) do nothing");
        SourceId retired = sourceId("alt/retired");
        long changeId = insertChange(retired, "CHANGELOG", "CHANGELOG.md", "Altes Projekt");
        insertOpenFindingFor(changeId, retired);
        checkDrift.enqueue(new ChangesRecorded(retired, List.of(new RecordedChange(changeId, retired, "CHANGELOG",
                RefKind.DEVELOP, COMMIT, "CHANGELOG.md", "Altes Projekt", "ADDED", false, false)), false));
        drain();
        assertThat(ai.calls()).isZero();
        // Parked with the empty hash: not taken for checked, so a new vault state can queue it again.
        assertThat(jdbc.queryForObject("select content_hash from drift_checked_change where change_id = ?", String.class, changeId))
                .isEmpty();
        int jobsBefore = jobsFor(retired);

        checkDrift.enqueue(new ChangesRecorded(vault, List.of(vaultChange("Retouren neu beschrieben")), false));
        drain();

        assertThat(jobsFor(retired)).as("the vault state queued a new check for the parked source").isGreaterThan(jobsBefore);
        assertThat(ai.calls()).isZero();
        assertThat(pendingCount()).isZero();
        assertThat(jdbc.queryForObject("select check_state from drift_finding where change_id = ?", String.class, changeId))
                .isEqualTo("NICHT_PRUEFBAR");
        assertThat(jdbc.queryForObject("select content_hash from drift_checked_change where change_id = ?", String.class, changeId))
                .isEmpty();
    }

    private int jobsFor(SourceId source) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "select count(*) from job where type = 'drift-check' and (payload->>'source')::bigint = ?", Integer.class, source.value()));
    }

    private long insertOpenFindingFor(long changeId, SourceId source) {
        jdbc.update("""
                insert into drift_finding (type, source_ids, fingerprint, origin, title, text, change_id)
                values ('WIDERSPRUCH', array[?]::bigint[], 'fp-retired', 'NEU', 'Altes Projekt', 'Text', ?)
                """, source.value(), changeId);
        return Objects.requireNonNull(jdbc.queryForObject(
                "select id from drift_finding where fingerprint = 'fp-retired'", Long.class));
    }

    @Test
    void openFindingIsResolvedByRecheckWhenTheVaultChanges() {
        mapped();
        checkDrift.enqueue(recorded(change("Expressversand")));
        drain();
        assertThat(findings("OFFEN")).isEqualTo(1);

        ai.mode(FakeChat.Mode.NONE);
        checkDrift.enqueue(new ChangesRecorded(vault, List.of(vaultChange("Retouren neu beschrieben")), false));
        drain();

        assertThat(ai.calls()).isEqualTo(2);
        assertThat(findings("BEHOBEN")).isEqualTo(1);
        assertThat(findings("OFFEN")).isZero();
    }

    @Test
    void baselineIsCheckedOnlyForMappedProjectsAndMarked() {
        checkDrift.enqueue(new ChangesRecorded(shop, List.of(baseline(change("unzugeordnet"))), true));
        drain();
        assertThat(ai.calls()).isZero();
        assertThat(pendingCount()).isZero();

        mapped();
        checkDrift.enqueue(new ChangesRecorded(shop, List.of(baseline(change("zugeordnet"))), true));
        drain();

        assertThat(ai.subjects()).containsExactly("zugeordnet");
        assertThat(jdbc.queryForList("select origin from drift_finding", String.class)).containsExactly("BESTAND");
    }

    @Test
    void newChangesBeatTheBaseline() {
        mapped();
        useBudget(limit - 1);
        checkDrift.enqueue(new ChangesRecorded(shop, List.of(baseline(change("alt"))), true));
        checkDrift.enqueue(recorded(change("neu")));

        drain();

        assertThat(ai.subjects()).containsExactly("neu");
        assertThat(pendingCount()).isEqualTo(1);
    }

    @Test
    void twoJobsForOneSourceAnalyseAndChargeEachChangeOnce() throws Exception {
        mapped();
        int usedBefore = budget.usedToday();
        checkDrift.enqueue(recorded(change("Eins"), change("Zwei")));
        ai.blockFirstCall();

        List<Throwable> errors = new CopyOnWriteArrayList<>();
        Thread first = Thread.ofVirtual().start(() -> run(errors));
        assertThat(ai.entered.await(10, TimeUnit.SECONDS)).isTrue();
        Thread second = Thread.ofVirtual().start(() -> run(errors));
        second.join(Duration.ofSeconds(10));
        ai.release.countDown();
        first.join(Duration.ofSeconds(20));
        second.join(Duration.ofSeconds(20));

        assertThat(errors).isEmpty();
        assertThat(ai.calls()).isEqualTo(2);
        assertThat(ai.subjects()).containsExactlyInAnyOrder("Eins", "Zwei");
        assertThat(budget.usedToday() - usedBefore).isEqualTo(2);
        assertThat(findings()).isEqualTo(2);
    }

    private void run(List<Throwable> errors) {
        try {
            checkDrift.process(new DriftCheckJob(shop));
        } catch (Throwable e) {
            errors.add(e);
        }
    }

    // --- fixture ----------------------------------------------------------------------------------------------------

    /** Maps the project to the vault through a note whose frontmatter names it. */
    private void mapped() {
        var commit = new CommitSha("b".repeat(40));
        var snapshot = writer.beginSnapshot(vault, RefKind.MAIN, commit);
        writer.addDocument(snapshot, new DocumentInput(NOTE, DocumentType.NOTE, NOTE,
                Map.of("projects", List.of("shop/backend")), List.of(), List.of(),
                List.of(new SectionInput(List.of("Retoure"), "retoure", "Retouren dauern vierzehn Tage.", "hash")),
                commit, Instant.parse("2026-01-01T00:00:00Z"), "Mara"));
        writer.activate(snapshot);
    }

    private RecordedChange change(String text) {
        long id = insertChange(shop, "CHANGELOG", "CHANGELOG.md", text);
        return new RecordedChange(id, shop, "CHANGELOG", RefKind.DEVELOP, COMMIT, "CHANGELOG.md", text,
                "ADDED", false, false);
    }

    private RecordedChange vaultChange(String text) {
        long id = insertChange(vault, "VAULT", NOTE, text);
        return new RecordedChange(id, vault, "VAULT", RefKind.MAIN, "c".repeat(40), NOTE, text, "OTHER", true, false);
    }

    private static RecordedChange baseline(RecordedChange c) {
        return new RecordedChange(c.id(), c.source(), c.kind(), c.ref(), c.commit(), c.path(), c.text(), c.category(),
                c.live(), true);
    }

    private static RecordedChange withText(RecordedChange c, String text) {
        return new RecordedChange(c.id(), c.source(), c.kind(), c.ref(), c.commit(), c.path(), text, c.category(),
                c.live(), c.baseline());
    }

    private ChangesRecorded recorded(RecordedChange... changes) {
        return new ChangesRecorded(shop, List.of(changes), false);
    }

    private long insertChange(SourceId source, String kind, String path, String text) {
        return Objects.requireNonNull(jdbc.queryForObject("""
                insert into change_entry (source_id, kind, normalized_key, occurred_at, author, commit_sha, path, text, stage)
                values (?, ?, ?, now(), 'Tester', ?, ?, ?, 'NOT_LIVE') returning id
                """, Long.class, source.value(), kind, kind + ":" + text, COMMIT, path, text));
    }

    private void useBudget(int used) {
        jdbc.update("insert into drift_check_budget(budget_day, checks_used) values (?, ?)",
                java.sql.Date.valueOf(LocalDate.now(clock.withZone(ZoneOffset.UTC))), used);
    }

    /** Runs due drift jobs as the worker would, moving the clock past each bundle window. */
    private void drain() {
        for (int round = 0; round < 10; round++) {
            clock.plus(Duration.ofMinutes(6));
            drainOnce();
        }
    }

    private void drainOnce() {
        for (Map<String, Object> row : jdbc.queryForList("""
                select id, payload::text as payload from job
                where type = 'drift-check' and status = 'QUEUED' and not_before <= ?
                order by priority desc, id
                """, Timestamp.from(clock.instant()))) {
            try {
                handler.handle(json.readValue((String) row.get("payload"), DriftCheckJob.class));
                jdbc.update("update job set status = 'DONE' where id = ?", row.get("id"));
            } catch (RetryLater later) {
                jdbc.update("update job set not_before = ? where id = ?",
                        OffsetDateTime.ofInstant(later.at(), ZoneOffset.UTC), row.get("id"));
            }
        }
    }

    private long jobs(String status) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "select count(*) from job where type = 'drift-check' and status = ?", Long.class, status));
    }

    private Instant notBefore() {
        return Objects.requireNonNull(jdbc.queryForObject(
                "select not_before from job where type = 'drift-check' and status = 'QUEUED'", OffsetDateTime.class))
                .toInstant();
    }

    private long pendingCount() {
        return Objects.requireNonNull(jdbc.queryForObject("select count(*) from drift_pending_change", Long.class));
    }

    private long findings() {
        return Objects.requireNonNull(jdbc.queryForObject("select count(*) from drift_finding", Long.class));
    }

    private long findings(String status) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "select count(*) from drift_finding where status = ?", Long.class, status));
    }

    private double discarded() {
        return metrics.counter("drift.findings.discarded").count();
    }

    private SourceId sourceId(String path) {
        return new SourceId(Objects.requireNonNull(
                jdbc.queryForObject("select id from source where gitlab_path = ?", Long.class, path)));
    }

    /** A clock the test moves forward; shared by the queue, the bundle window and the budget day. */
    static final class MutableClock extends Clock {
        private volatile Instant now = Instant.now();
        void set(Instant value) { now = value; }
        void plus(Duration duration) { now = now.plus(duration); }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return Clock.fixed(now, zone); }
        @Override public Instant instant() { return now; }
    }

    /**
     * Model stand-in. It answers like a model that follows the prompt: a gap finding that quotes the change and names
     * the searched area, which the real evidence validation then checks.
     */
    static final class FakeChat implements ChatModelGateway {
        enum Mode { GAP, NONE, BAD_QUOTE, GARBAGE }

        private final JsonMapper json = JsonMapper.builder().build();
        private final AtomicInteger calls = new AtomicInteger();
        private final List<String> subjects = new CopyOnWriteArrayList<>();
        private volatile Mode mode = Mode.GAP;
        private volatile int failFromCall = Integer.MAX_VALUE;
        private volatile boolean blockFirst;
        volatile CountDownLatch entered = new CountDownLatch(0);
        volatile CountDownLatch release = new CountDownLatch(0);

        void reset() {
            calls.set(0);
            subjects.clear();
            mode = Mode.GAP;
            failFromCall = Integer.MAX_VALUE;
            blockFirst = false;
        }

        void mode(Mode value) { mode = value; }
        void failFromCall(int call) { failFromCall = call; }
        void recover() { failFromCall = Integer.MAX_VALUE; }
        void blockFirstCall() {
            entered = new CountDownLatch(1);
            release = new CountDownLatch(1);
            blockFirst = true;
        }
        int calls() { return calls.get(); }
        List<String> subjects() { return new ArrayList<>(subjects); }

        @Override public <T> T structured(PromptRef prompt, Map<String, Object> vars, Class<T> type) {
            int call = calls.incrementAndGet();
            subjects.add(String.valueOf(vars.get("change")));
            if (call == 1 && blockFirst) {
                entered.countDown();
                try {
                    release.await(15, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (call >= failFromCall) throw new AiUnavailableException();
            Object answer = switch (mode) {
                case NONE -> Map.of("finding", false);
                case GAP -> gap(vars, String.valueOf(vars.get("change")));
                case BAD_QUOTE -> gap(vars, "Das steht nirgends");
                case GARBAGE -> throw new AiInvalidOutputException();
            };
            return json.readValue(json.writeValueAsString(answer), type);
        }

        private static Map<String, Object> gap(Map<String, Object> vars, String quote) {
            String searched = String.valueOf(vars.get("searchedPaths")).lines().findFirst().orElse("");
            return Map.of("finding", true, "type", "FACHLICH_FEHLT", "title", "Nicht im Vault gefunden",
                    "text", "Keine Entsprechung gefunden",
                    "quotes", List.of(Map.of("source", vars.get("changeSource"), "path", vars.get("changePath"),
                            "ref", vars.get("changeRef"), "commit", vars.get("changeCommit"), "text", quote)),
                    "searchedAreas", List.of(Map.of("source", vars.get("searchedSource"), "paths", List.of(searched),
                            "rejectedCandidates", List.of())));
        }

        @Override public Flux<String> stream(PromptRef prompt, List<ChatTurn> turns) { return Flux.empty(); }
    }
}
