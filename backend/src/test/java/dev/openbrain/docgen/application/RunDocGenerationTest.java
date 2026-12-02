package dev.openbrain.docgen.application;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.AuthSettings;
import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.GitLabSettings;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.VaultSettings;
import dev.openbrain.docgen.application.port.CodeReader;
import dev.openbrain.docgen.application.port.DocRunStore;
import dev.openbrain.docgen.domain.DocDiff;
import dev.openbrain.docgen.domain.DocFile;
import dev.openbrain.docgen.domain.DocGenException;
import dev.openbrain.docgen.domain.DocGrouping;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.docgen.domain.DocRunId;
import dev.openbrain.docgen.domain.DocRunStatus;
import dev.openbrain.docgen.domain.DocTemplate;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.platform.ai.AiInvalidOutputException;
import dev.openbrain.platform.ai.AiUnavailableException;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.ChatTurn;
import dev.openbrain.platform.ai.PromptLibrary;
import dev.openbrain.platform.ai.PromptRef;
import dev.openbrain.platform.jobs.JobQueue;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import tools.jackson.databind.json.JsonMapper;

class RunDocGenerationTest {

    private static final SourceId VAULT_ID = new SourceId(1);
    private static final SourceId PROJECT_ID = new SourceId(2);
    private static final SourceId OTHER_PROJECT_ID = new SourceId(3);
    private static final CommitSha C1 = new CommitSha("1".repeat(40));
    private static final CommitSha C2 = new CommitSha("2".repeat(40));

    private InMemoryStore store;
    private FakeCodeReader codeReader;
    private FakeChatModelGateway ai;
    private Clock clock;
    private RunDocGeneration handler;
    private StartDocRun startDocRun;
    private RefreshAndRegenerate refresh;
    private DiffDocRuns diffDocRuns;
    private GetDocRuns getDocRuns;
    private JobQueue jobQueue;
    private CurrentUser user;
    private AccessScope scope;
    private AccessScope scopeWithoutProject;
    private ProjectSource project;

    @BeforeEach
    void setUp() {
        project = new ProjectSource(
                new SourceRef(PROJECT_ID, SourceKind.PROJECT, "demo/shop-backend"),
                "Shop Backend",
                "main",
                "prod",
                "CHANGELOG.md",
                "README.md",
                List.of("docs/**/*.md"),
                List.of(),
                List.of(),
                List.of(),
                List.of("src/**"));
        ProjectSource disabledProject = new ProjectSource(
                new SourceRef(OTHER_PROJECT_ID, SourceKind.PROJECT, "demo/disabled"),
                "Disabled",
                "main",
                "prod",
                "CHANGELOG.md",
                "README.md",
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of());
        Catalog catalog = new Catalog(
                new SourceRef(VAULT_ID, SourceKind.VAULT, "demo/vault"),
                new VaultSettings("main", List.of("**/*.md"), List.of(), "inbox/", List.of()),
                List.of(project, disabledProject),
                new AiSettings("https://ai.example/v1", "key", "gpt-test", "embed-test", 1024, 200),
                new GitLabSettings("https://gitlab.example", "pat", ""),
                new AuthSettings(true));
        CatalogHolder holder = new CatalogHolder(() -> Optional.of(catalog), e -> {});
        holder.initSilently();

        store = new InMemoryStore();
        codeReader = new FakeCodeReader();
        ai = new FakeChatModelGateway();
        clock = Clock.fixed(Instant.parse("2026-12-02T08:00:00Z"), ZoneOffset.UTC);
        jobQueue = mock(JobQueue.class);
        startDocRun = new StartDocRun(holder, store, jobQueue, clock);
        refresh = new RefreshAndRegenerate(startDocRun, jobQueue, clock);
        handler = new RunDocGeneration(
                holder, store, codeReader, ai, new PromptLibrary(), new SecretScanner(), clock, JsonMapper.builder().build(), 100);
        diffDocRuns = new DiffDocRuns(holder, store, codeReader);
        getDocRuns = new GetDocRuns(store);

        user = new CurrentUser(new UserId(10), "mara@firma.de", "Mara", Role.USER);
        scope = scopeOfAs(user.id(), VAULT_ID, PROJECT_ID);
        scopeWithoutProject = scopeOfAs(user.id(), VAULT_ID);
    }

    @Test
    void producesFilesWithFrontmatterAndSources() {
        codeReader.snapshot = new CodeReader.CodeSnapshot(
                C1,
                List.of(
                        file("src/order/Order.java", "class Order {}"),
                        file("src/billing/Invoice.java", "class Invoice {}")));

        DocRunId id = startDocRun.start(scope, user, PROJECT_ID, DocTemplate.SPEC, null);
        handler.handle(new DocRunJobPayload(id.value()));

        DocRun run = getDocRuns.get(scope, id);
        assertThat(run.status()).isEqualTo(DocRunStatus.DONE);
        assertThat(run.targetFolder()).isEqualTo("generiert/demo-shop-backend/");
        assertThat(run.files()).extracting(DocFile::path)
                .contains("spezifikation/index.md", "spezifikation/order.md", "spezifikation/billing.md");
        assertThat(run.file("spezifikation/order.md").content())
                .startsWith("---\ngenerated: true\nsource: demo/shop-backend\ncommit: " + C1.value() + "\ntemplate: SPEC\n---")
                .contains("Quellen: `src/order/Order.java`");
    }

    @Test
    void masksSecretsBeforeAiAndCountsThem() {
        codeReader.snapshot = new CodeReader.CodeSnapshot(
                C1,
                List.of(file("src/a/SecretClient.java", "String token = \"glpat-abcdefghij1234567890\";")));

        DocRunId id = startDocRun.start(scope, user, PROJECT_ID, DocTemplate.TECH_DOCS, "custom/docs");
        handler.handle(new DocRunJobPayload(id.value()));

        DocRun run = getDocRuns.get(scope, id);
        assertThat(run.status()).isEqualTo(DocRunStatus.DONE);
        assertThat(run.maskedSecrets()).isEqualTo(1);
        assertThat(ai.seenPrompts).noneMatch(p -> p.contains("glpat-abcdefghij1234567890"));
        assertThat(ai.seenPrompts).anyMatch(p -> p.contains("[REDACTED]"));
        assertThat(run.files()).extracting(DocFile::path).contains("technik/index.md");
    }

    @Test
    void invalidAiOutputForOneGroupDoesNotFailRunAndMarksIndex() {
        codeReader.snapshot = new CodeReader.CodeSnapshot(
                C1,
                List.of(
                        file("src/order/Order.java", "class Order {}"),
                        file("src/billing/Invoice.java", "class Invoice {}")));
        ai.failGroup = "src/billing";

        DocRunId id = startDocRun.start(scope, user, PROJECT_ID, DocTemplate.SPEC, null);
        handler.handle(new DocRunJobPayload(id.value()));

        DocRun run = getDocRuns.get(scope, id);
        assertThat(run.status()).isEqualTo(DocRunStatus.DONE);
        assertThat(run.file("spezifikation/index.md").content()).contains("nicht dokumentiert: src/billing");
    }

    @Test
    void incrementalRerunWithoutChangesUsesZeroAiCallsAndOneChangeOnlyReSummarizesChangedGroup() {
        codeReader.snapshot = new CodeReader.CodeSnapshot(
                C1,
                List.of(
                        file("src/order/Order.java", "class Order {}"),
                        file("src/billing/Invoice.java", "class Invoice {}")));
        DocRunId run1 = startDocRun.start(scope, user, PROJECT_ID, DocTemplate.SPEC, null);
        handler.handle(new DocRunJobPayload(run1.value()));
        assertThat(ai.summarizeCalls.get()).isEqualTo(2);
        assertThat(ai.reduceCalls.get()).isEqualTo(1);

        // Second run with zero code changes -> 0 AI calls, all UNCHANGED
        ai.resetCounts();
        DocRunId run2 = startDocRun.start(scope, user, PROJECT_ID, DocTemplate.SPEC, null);
        handler.handle(new DocRunJobPayload(run2.value()));
        assertThat(ai.summarizeCalls.get()).isZero();
        assertThat(ai.reduceCalls.get()).isZero();
        DocDiff unchangedDiff = diffDocRuns.diff(scope, run2);
        assertThat(unchangedDiff.files()).allMatch(f -> f.kind() == DocDiff.ChangeKind.UNCHANGED);

        // Third run with one file changed and billing deleted -> 1 summarize call + 1 reduce, billing REMOVED
        ai.resetCounts();
        codeReader.snapshot = new CodeReader.CodeSnapshot(
                C2,
                List.of(file("src/order/Order.java", "class Order { int qty = 2; }")));
        codeReader.commits = List.of("b2c3d4e feat: quantity");
        DocRunId run3 = startDocRun.start(scope, user, PROJECT_ID, DocTemplate.SPEC, null);
        handler.handle(new DocRunJobPayload(run3.value()));

        assertThat(ai.summarizeCalls.get()).isEqualTo(1);
        assertThat(ai.reduceCalls.get()).isEqualTo(1);
        DocDiff diff = diffDocRuns.diff(scope, run3);
        assertThat(diff.codeCommits()).containsExactly("b2c3d4e feat: quantity");
        assertThat(diff.files())
                .anySatisfy(f -> {
                    assertThat(f.path()).isEqualTo("spezifikation/billing.md");
                    assertThat(f.kind()).isEqualTo(DocDiff.ChangeKind.REMOVED);
                })
                .anySatisfy(f -> {
                    assertThat(f.path()).isEqualTo("spezifikation/order.md");
                    assertThat(f.kind()).isEqualTo(DocDiff.ChangeKind.CHANGED);
                });
    }

    @Test
    void enforcesAccessScopeCodeDisabledAndDailyLimit() {
        assertThatThrownBy(() -> startDocRun.start(scopeWithoutProject, user, PROJECT_ID, DocTemplate.SPEC, null))
                .isInstanceOf(DocGenException.class)
                .extracting(e -> ((DocGenException) e).code())
                .isEqualTo(DocGenException.Code.DOCGEN_NOT_FOUND);

        AccessScope scopeWithDisabled = scopeOfAs(user.id(), OTHER_PROJECT_ID);
        assertThatThrownBy(() -> startDocRun.start(scopeWithDisabled, user, OTHER_PROJECT_ID, DocTemplate.SPEC, null))
                .isInstanceOf(DocGenException.class)
                .extracting(e -> ((DocGenException) e).code())
                .isEqualTo(DocGenException.Code.DOCGEN_CODE_DISABLED);

        codeReader.snapshot = new CodeReader.CodeSnapshot(C1, List.of(file("src/order/Order.java", "class Order {}")));
        DocRunId id = refresh.run(scope, user, PROJECT_ID, DocTemplate.CHANGE_EXPLAINER, null);
        verify(jobQueue).enqueue(org.mockito.ArgumentMatchers.eq("sync"), anyString(), any(), any(), anyInt());
        handler.handle(new DocRunJobPayload(id.value()));

        DocRun changeRun = getDocRuns.get(scope, id);
        assertThat(changeRun.status()).isEqualTo(DocRunStatus.DONE);
        assertThat(changeRun.file("aenderungen/2026-12-02.md").content()).contains("Quellen:");

        assertThatThrownBy(() -> getDocRuns.get(scopeWithoutProject, id))
                .isInstanceOf(DocGenException.class)
                .extracting(e -> ((DocGenException) e).code())
                .isEqualTo(DocGenException.Code.DOCGEN_NOT_FOUND);

        assertThatThrownBy(() -> diffDocRuns.diff(scopeWithoutProject, id))
                .isInstanceOf(DocGenException.class)
                .extracting(e -> ((DocGenException) e).code())
                .isEqualTo(DocGenException.Code.DOCGEN_NOT_FOUND);
    }

    @Test
    void marksFailedWhenDailyLimitReachedOrAiUnavailable() {
        store.dailyUsed = 100;
        codeReader.snapshot = new CodeReader.CodeSnapshot(C1, List.of(file("src/order/Order.java", "class Order {}")));
        DocRunId limitRun = startDocRun.start(scope, user, PROJECT_ID, DocTemplate.SPEC, null);
        handler.handle(new DocRunJobPayload(limitRun.value()));
        assertThat(getDocRuns.get(scope, limitRun).status()).isEqualTo(DocRunStatus.FAILED);
        assertThat(getDocRuns.get(scope, limitRun).error()).contains("DOCGEN_LIMIT_REACHED");

        store.dailyUsed = 0;
        ai.unavailable = true;
        DocRunId aiDownRun = startDocRun.start(scope, user, PROJECT_ID, DocTemplate.SPEC, null);
        handler.handle(new DocRunJobPayload(aiDownRun.value()));
        assertThat(getDocRuns.get(scope, aiDownRun).status()).isEqualTo(DocRunStatus.FAILED);
    }

    private static CodeReader.CodeFile file(String path, String content) {
        return new CodeReader.CodeFile(path, content, DocGrouping.sha256(content));
    }

    private static final class FakeCodeReader implements CodeReader {
        CodeSnapshot snapshot = new CodeSnapshot(C1, List.of());
        List<String> commits = List.of();

        @Override
        public CodeSnapshot read(ProjectSource project) {
            return snapshot;
        }

        @Override
        public List<String> commitSubjectsBetween(ProjectSource project, CommitSha base, CommitSha head, int limit) {
            return commits;
        }
    }

    private static final class FakeChatModelGateway implements ChatModelGateway {
        final List<String> seenPrompts = new ArrayList<>();
        final AtomicInteger summarizeCalls = new AtomicInteger();
        final AtomicInteger reduceCalls = new AtomicInteger();
        @Nullable String failGroup;
        boolean unavailable;

        void resetCounts() {
            summarizeCalls.set(0);
            reduceCalls.set(0);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T structured(PromptRef prompt, Map<String, Object> vars, Class<T> type) {
            seenPrompts.add(vars.toString());
            if (unavailable) {
                throw new AiUnavailableException();
            }
            if (type == RunDocGeneration.GroupSummaryJson.class) {
                summarizeCalls.incrementAndGet();
                String group = String.valueOf(vars.get("group"));
                if (group.equals(failGroup)) {
                    throw new AiInvalidOutputException();
                }
                String mod = DocGrouping.moduleName(group);
                return (T) new RunDocGeneration.GroupSummaryJson(
                        mod, "Modul " + mod, "Beschreibung " + vars.get("files"), List.of(mod), List.of("Regel 1"));
            }
            if (type == RunDocGeneration.GeneratedDocSetJson.class) {
                reduceCalls.incrementAndGet();
                if (prompt.key().equals("docgen-change.v1")) {
                    String path = String.valueOf(vars.get("targetPath"));
                    return (T) new RunDocGeneration.GeneratedDocSetJson(
                            List.of(new RunDocGeneration.GeneratedFileJson(path, "# Änderungen\n\nAlles erklärt.")));
                }
                String prefix = prompt.key().equals("docgen-tech.v1") ? "technik/" : "spezifikation/";
                String summaries = String.valueOf(vars.get("summaries"));
                List<RunDocGeneration.GeneratedFileJson> out = new ArrayList<>();
                out.add(new RunDocGeneration.GeneratedFileJson(prefix + "index.md", "# Index\n\n- [[" + prefix + "order]]"));
                if (summaries.contains("\"order\"")) {
                    out.add(new RunDocGeneration.GeneratedFileJson(prefix + "order.md", "# Order\n\nBestellregeln."));
                }
                if (summaries.contains("\"billing\"")) {
                    out.add(new RunDocGeneration.GeneratedFileJson(prefix + "billing.md", "# Billing\n\nRechnungen."));
                }
                if (summaries.contains("\"a\"")) {
                    out.add(new RunDocGeneration.GeneratedFileJson(prefix + "a.md", "# A\n\nClient."));
                }
                return (T) new RunDocGeneration.GeneratedDocSetJson(out);
            }
            throw new IllegalArgumentException("Unexpected type " + type);
        }

        @Override
        public Flux<String> stream(PromptRef prompt, List<ChatTurn> turns) {
            return Flux.empty();
        }
    }

    private static final class InMemoryStore implements DocRunStore {
        private final AtomicLong seq = new AtomicLong(1);
        private final Map<Long, DocRun> runs = new LinkedHashMap<>();
        private final Map<String, String> cache = new LinkedHashMap<>();
        int dailyUsed;

        @Override
        public DocRun createQueued(
                SourceId sourceId, String projectPath, DocTemplate template, String targetKind, String targetFolder,
                @Nullable DocRunId baseRunId, long createdBy, Instant createdAt) {
            long id = seq.getAndIncrement();
            DocRun run = new DocRun(
                    new DocRunId(id), sourceId, projectPath, template, targetKind, targetFolder,
                    null, baseRunId, DocRunStatus.QUEUED, null, 0, createdBy, createdAt, null, List.of());
            runs.put(id, run);
            return run;
        }

        @Override
        public Optional<DocRun> findById(DocRunId id) {
            return Optional.ofNullable(runs.get(id.value()));
        }

        @Override
        public Optional<DocRun> findLatestDone(SourceId sourceId, DocTemplate template) {
            return runs.values().stream()
                    .filter(r -> r.sourceId().equals(sourceId) && r.template() == template && r.status() == DocRunStatus.DONE)
                    .reduce((first, second) -> second);
        }

        @Override
        public List<DocRun> listForSources(Set<SourceId> readableSources, @Nullable SourceId filterSource, int limit) {
            return runs.values().stream()
                    .filter(r -> readableSources.contains(r.sourceId()))
                    .filter(r -> filterSource == null || r.sourceId().equals(filterSource))
                    .toList();
        }

        @Override
        public void markRunning(DocRunId id) {
            DocRun r = runs.get(id.value());
            if (r != null) {
                runs.put(id.value(), new DocRun(
                        r.id(), r.sourceId(), r.projectPath(), r.template(), r.targetKind(), r.targetFolder(),
                        r.commit(), r.baseRunId(), DocRunStatus.RUNNING, null, r.maskedSecrets(), r.createdBy(),
                        r.createdAt(), null, r.files()));
            }
        }

        @Override
        public void markDone(DocRunId id, CommitSha commit, int maskedSecrets, List<DocFile> files, Instant finishedAt) {
            DocRun r = runs.get(id.value());
            if (r != null) {
                runs.put(id.value(), new DocRun(
                        r.id(), r.sourceId(), r.projectPath(), r.template(), r.targetKind(), r.targetFolder(),
                        commit, r.baseRunId(), DocRunStatus.DONE, null, maskedSecrets, r.createdBy(),
                        r.createdAt(), finishedAt, files));
            }
        }

        @Override
        public void markFailed(DocRunId id, @Nullable CommitSha commit, int maskedSecrets, String error, Instant finishedAt) {
            DocRun r = runs.get(id.value());
            if (r != null) {
                runs.put(id.value(), new DocRun(
                        r.id(), r.sourceId(), r.projectPath(), r.template(), r.targetKind(), r.targetFolder(),
                        commit, r.baseRunId(), DocRunStatus.FAILED, error, maskedSecrets, r.createdBy(),
                        r.createdAt(), finishedAt, r.files()));
            }
        }

        @Override
        public Optional<String> findCachedSummary(String contentHash, String model) {
            return Optional.ofNullable(cache.get(contentHash + "::" + model));
        }

        @Override
        public void saveCachedSummary(String contentHash, String model, String summaryJson, Instant createdAt) {
            cache.put(contentHash + "::" + model, summaryJson);
        }

        @Override
        public boolean tryConsumeDailyFiles(LocalDate day, int filesCount, int dailyLimit) {
            if (dailyUsed + filesCount > dailyLimit) {
                return false;
            }
            dailyUsed += filesCount;
            return true;
        }
    }
}
