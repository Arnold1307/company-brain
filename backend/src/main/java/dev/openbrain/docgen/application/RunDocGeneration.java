package dev.openbrain.docgen.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.docgen.application.port.CodeReader;
import dev.openbrain.docgen.application.port.DocRunStore;
import dev.openbrain.docgen.domain.DocFile;
import dev.openbrain.docgen.domain.DocGenException;
import dev.openbrain.docgen.domain.DocGrouping;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.docgen.domain.DocRunId;
import dev.openbrain.docgen.domain.DocRunStatus;
import dev.openbrain.docgen.domain.DocTemplate;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.platform.ai.AiInvalidOutputException;
import dev.openbrain.platform.ai.AiUnavailableException;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.PromptLibrary;
import dev.openbrain.platform.ai.PromptRef;
import dev.openbrain.platform.jobs.JobHandler;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.json.JsonMapper;

/** Executes queued {@code docgen} jobs: reads code paths, masks secrets, caches summaries, and renders docs. */
public final class RunDocGeneration implements JobHandler<DocRunJobPayload> {

    private static final Logger LOG = LoggerFactory.getLogger(RunDocGeneration.class);
    private static final String RUN_INPUT_PREFIX = "run-input:";

    private final CatalogHolder catalogHolder;
    private final DocRunStore store;
    private final CodeReader codeReader;
    private final ChatModelGateway chat;
    private final PromptRef summarizePrompt;
    private final PromptRef specPrompt;
    private final PromptRef techPrompt;
    private final PromptRef changePrompt;
    private final SecretScanner secrets;
    private final Clock clock;
    private final JsonMapper json;
    private final int dailyFileLimit;

    public RunDocGeneration(
            CatalogHolder catalogHolder,
            DocRunStore store,
            CodeReader codeReader,
            ChatModelGateway chat,
            PromptLibrary prompts,
            SecretScanner secrets,
            Clock clock,
            JsonMapper json,
            int dailyFileLimit) {
        this.catalogHolder = catalogHolder;
        this.store = store;
        this.codeReader = codeReader;
        this.chat = chat;
        this.summarizePrompt = prompts.load("docgen-summarize.v1");
        this.specPrompt = prompts.load("docgen-spec.v1");
        this.techPrompt = prompts.load("docgen-tech.v1");
        this.changePrompt = prompts.load("docgen-change.v1");
        this.secrets = secrets;
        this.clock = clock;
        this.json = json;
        this.dailyFileLimit = dailyFileLimit;
    }

    @Override
    public String type() {
        return DocRunJobPayload.TYPE;
    }

    @Override
    public Class<DocRunJobPayload> payloadType() {
        return DocRunJobPayload.class;
    }

    @Override
    public void handle(DocRunJobPayload payload) {
        DocRunId runId = new DocRunId(payload.runId());
        DocRun run = store.findById(runId).orElse(null);
        if (run == null) {
            return;
        }
        Catalog catalog = catalogHolder.current().orElse(null);
        if (catalog == null) {
            store.markFailed(runId, null, 0, "Open Brain ist noch nicht eingerichtet.", clock.instant());
            return;
        }
        ProjectSource project = catalog.projects().stream()
                .filter(p -> p.ref().id().equals(run.sourceId()))
                .findFirst()
                .orElse(null);
        if (project == null) {
            store.markFailed(runId, null, 0, "Projekt ist nicht mehr konfiguriert.", clock.instant());
            return;
        }
        String chatModel = catalog.ai().chatModel();
        store.markRunning(runId);

        CodeReader.CodeSnapshot snapshot;
        try {
            snapshot = codeReader.read(project);
        } catch (DocGenException e) {
            store.markFailed(runId, null, 0, e.code().name() + ": " + e.getMessage(), clock.instant());
            return;
        } catch (RuntimeException e) {
            LOG.warn("Doc run {} failed reading code", runId.value(), e);
            store.markFailed(runId, null, 0, "Quellcode konnte nicht gelesen werden.", clock.instant());
            return;
        }

        int maskedSecrets = 0;
        List<DocGrouping.GroupFile> maskedFiles = new ArrayList<>(snapshot.files().size());
        for (CodeReader.CodeFile file : snapshot.files()) {
            int hits = secrets.scan(file.content()).size();
            maskedSecrets += hits;
            String safeContent = hits > 0 ? secrets.mask(file.content()) : file.content();
            maskedFiles.add(new DocGrouping.GroupFile(
                    file.path(), safeContent, DocGrouping.sha256(safeContent)));
        }

        String allFilesHash = DocGrouping.groupHash(maskedFiles, chatModel);
        DocRun baseRun = run.baseRunId() == null ? null : store.findById(run.baseRunId()).orElse(null);
        if (baseRun != null
                && baseRun.status() == DocRunStatus.DONE
                && !baseRun.files().isEmpty()
                && matchesBaseRunInput(baseRun.id(), chatModel, allFilesHash)) {
            saveRunInputHash(runId, chatModel, allFilesHash);
            store.markDone(runId, snapshot.commit(), maskedSecrets, baseRun.files(), clock.instant());
            return;
        }

        List<DocGrouping.CodeGroup> groups = DocGrouping.group(maskedFiles, chatModel);
        Map<String, GroupSummaryJson> summaries = new LinkedHashMap<>();
        List<DocGrouping.CodeGroup> toSummarize = new ArrayList<>();
        int uncachedFileCount = 0;

        for (DocGrouping.CodeGroup group : groups) {
            Optional<String> cached = store.findCachedSummary(group.groupHash(), chatModel);
            if (cached.isPresent()) {
                GroupSummaryJson parsed = parseSummary(cached.get());
                if (parsed != null) {
                    summaries.put(group.key(), parsed);
                    continue;
                }
            }
            toSummarize.add(group);
            uncachedFileCount += group.files().size();
        }

        if (uncachedFileCount > 0
                && !store.tryConsumeDailyFiles(LocalDate.now(clock), uncachedFileCount, dailyFileLimit)) {
            store.markFailed(
                    runId,
                    snapshot.commit(),
                    maskedSecrets,
                    DocGenException.Code.DOCGEN_LIMIT_REACHED.name()
                            + ": Tageslimit ("
                            + dailyFileLimit
                            + " Dateien) erreicht.",
                    clock.instant());
            return;
        }

        List<String> failedGroups = new ArrayList<>();
        for (DocGrouping.CodeGroup group : toSummarize) {
            try {
                GroupSummaryJson summary = summarizeGroup(project, group);
                if (summary == null) {
                    failedGroups.add(group.key());
                    continue;
                }
                summaries.put(group.key(), summary);
                store.saveCachedSummary(
                        group.groupHash(), chatModel, json.writeValueAsString(summary), clock.instant());
            } catch (AiInvalidOutputException invalid) {
                failedGroups.add(group.key());
            } catch (AiUnavailableException unavailable) {
                store.markFailed(
                        runId,
                        snapshot.commit(),
                        maskedSecrets,
                        "KI-Anbieter ist nicht erreichbar.",
                        clock.instant());
                return;
            }
        }

        if (summaries.isEmpty() && !groups.isEmpty()) {
            store.markFailed(
                    runId,
                    snapshot.commit(),
                    maskedSecrets,
                    "KI konnte keine Code-Gruppe zusammenfassen.",
                    clock.instant());
            return;
        }

        List<DocFile> outputFiles;
        try {
            outputFiles = reduceFiles(
                    run, project, snapshot.commit(), baseRun, maskedFiles, summaries, failedGroups);
        } catch (AiUnavailableException | AiInvalidOutputException failed) {
            store.markFailed(
                    runId,
                    snapshot.commit(),
                    maskedSecrets,
                    "Dokumentation konnte aus den Zusammenfassungen nicht erzeugt werden.",
                    clock.instant());
            return;
        }

        saveRunInputHash(runId, chatModel, allFilesHash);
        store.markDone(runId, snapshot.commit(), maskedSecrets, outputFiles, clock.instant());
    }

    private @Nullable GroupSummaryJson summarizeGroup(ProjectSource project, DocGrouping.CodeGroup group) {
        Map<String, Object> vars = Map.of(
                "project", project.ref().project(),
                "group", group.key(),
                "files", renderGroupFiles(group));
        return chat.structured(summarizePrompt, vars, GroupSummaryJson.class);
    }

    private List<DocFile> reduceFiles(
            DocRun run,
            ProjectSource project,
            CommitSha commit,
            @Nullable DocRun baseRun,
            List<DocGrouping.GroupFile> maskedFiles,
            Map<String, GroupSummaryJson> summaries,
            List<String> failedGroups) {
        List<String> allSourcePaths = maskedFiles.stream().map(DocGrouping.GroupFile::path).toList();
        String summariesJson = DocGrouping.neutralise(json.writeValueAsString(summaries));
        String failedText = failedGroups.isEmpty() ? "keine" : String.join(", ", failedGroups);

        GeneratedDocSetJson generated;
        if (run.template() == DocTemplate.CHANGE_EXPLAINER) {
            CommitSha baseCommit = baseRun == null ? null : baseRun.commit();
            List<String> commits = baseCommit == null
                    ? List.of()
                    : codeReader.commitSubjectsBetween(project, baseCommit, commit, 50);
            String targetPath = DocTemplate.CHANGE_EXPLAINER.prefix() + LocalDate.now(clock) + ".md";
            Map<String, Object> vars = Map.of(
                    "project", project.ref().project(),
                    "targetPath", targetPath,
                    "baseCommit", baseCommit == null ? "" : baseCommit.value(),
                    "commit", commit.value(),
                    "commits", commits.isEmpty() ? "(keine vorherigen Commits)" : DocGrouping.neutralise(String.join("\n", commits)),
                    "summaries", summariesJson);
            generated = chat.structured(changePrompt, vars, GeneratedDocSetJson.class);
        } else {
            PromptRef templatePrompt = run.template() == DocTemplate.TECH_DOCS ? techPrompt : specPrompt;
            Map<String, Object> vars = Map.of(
                    "project", project.ref().project(),
                    "commit", commit.value(),
                    "failedGroups", failedText,
                    "summaries", summariesJson);
            generated = chat.structured(templatePrompt, vars, GeneratedDocSetJson.class);
        }

        List<GeneratedFileJson> rawFiles = generated == null || generated.files() == null ? List.of() : generated.files();
        if (rawFiles.isEmpty()) {
            throw new AiInvalidOutputException();
        }

        Map<String, List<String>> pathsByModule = moduleSourcePaths(maskedFiles);
        Map<String, DocFile> normalized = new LinkedHashMap<>();
        int indexCounter = 0;
        for (GeneratedFileJson file : rawFiles) {
            if (file == null || file.content() == null || file.content().isBlank()) {
                continue;
            }
            indexCounter++;
            String fallback = run.template() == DocTemplate.CHANGE_EXPLAINER
                    ? LocalDate.now(clock) + ".md"
                    : "modul-" + indexCounter + ".md";
            String docPath = DocGrouping.safeRelativeDocPath(file.path(), run.template(), fallback);
            List<String> sourcePaths = resolveSourcePathsForDoc(docPath, pathsByModule, allSourcePaths);
            String body = file.content();
            if (docPath.endsWith("/index.md") && !failedGroups.isEmpty() && !body.contains("nicht dokumentiert")) {
                body = body.stripTrailing() + "\n\n## Hinweise\n\n- nicht dokumentiert: "
                        + String.join(", ", failedGroups);
            }
            String formatted = DocGrouping.ensureFrontmatterAndSources(
                    body, project.ref().project(), commit, run.template(), sourcePaths);
            normalized.put(docPath, new DocFile(docPath, formatted, DocGrouping.sha256(formatted), sourcePaths));
        }

        if (normalized.isEmpty()) {
            throw new AiInvalidOutputException();
        }

        if (run.template() != DocTemplate.CHANGE_EXPLAINER) {
            String indexPath = run.template().prefix() + "index.md";
            if (!normalized.containsKey(indexPath)) {
                StringBuilder idx = new StringBuilder("# Übersicht: ").append(project.displayName()).append("\n\n");
                for (String path : normalized.keySet()) {
                    String linkTarget = path.substring(0, path.length() - 3);
                    idx.append("- [[").append(linkTarget).append("]]\n");
                }
                if (!failedGroups.isEmpty()) {
                    idx.append("\n## Hinweise\n\n- nicht dokumentiert: ")
                            .append(String.join(", ", failedGroups))
                            .append('\n');
                }
                String formattedIndex = DocGrouping.ensureFrontmatterAndSources(
                        idx.toString(), project.ref().project(), commit, run.template(), allSourcePaths);
                normalized.put(
                        indexPath,
                        new DocFile(indexPath, formattedIndex, DocGrouping.sha256(formattedIndex), allSourcePaths));
            }
        }
        return List.copyOf(normalized.values());
    }

    private static Map<String, List<String>> moduleSourcePaths(List<DocGrouping.GroupFile> files) {
        Map<String, Set<String>> grouped = new LinkedHashMap<>();
        for (DocGrouping.GroupFile file : files) {
            String module = DocGrouping.moduleName(DocGrouping.directoryOf(file.path()));
            grouped.computeIfAbsent(module, ignored -> new LinkedHashSet<>()).add(file.path());
        }
        Map<String, List<String>> result = new LinkedHashMap<>();
        grouped.forEach((k, v) -> result.put(k, List.copyOf(v)));
        return result;
    }

    private static List<String> resolveSourcePathsForDoc(
            String docPath, Map<String, List<String>> pathsByModule, List<String> allSourcePaths) {
        int slash = docPath.lastIndexOf('/');
        String file = slash >= 0 ? docPath.substring(slash + 1) : docPath;
        if (file.endsWith(".md")) {
            file = file.substring(0, file.length() - 3);
        }
        List<String> direct = pathsByModule.get(file);
        return direct != null && !direct.isEmpty() ? direct : allSourcePaths;
    }

    private static String renderGroupFiles(DocGrouping.CodeGroup group) {
        StringBuilder sb = new StringBuilder();
        for (DocGrouping.GroupFile file : group.files()) {
            sb.append("### ").append(file.path()).append('\n');
            sb.append("```\n").append(DocGrouping.neutralise(file.content())).append("\n```\n");
        }
        return sb.toString();
    }

    private boolean matchesBaseRunInput(DocRunId baseRunId, String model, String expectedHash) {
        Optional<String> cached = store.findCachedSummary(RUN_INPUT_PREFIX + baseRunId.value(), model);
        if (cached.isEmpty()) {
            return false;
        }
        try {
            RunInputHashJson parsed = json.readValue(cached.get(), RunInputHashJson.class);
            return parsed != null && expectedHash.equals(parsed.hash());
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void saveRunInputHash(DocRunId runId, String model, String allFilesHash) {
        store.saveCachedSummary(
                RUN_INPUT_PREFIX + runId.value(),
                model,
                json.writeValueAsString(new RunInputHashJson(allFilesHash)),
                clock.instant());
    }

    private @Nullable GroupSummaryJson parseSummary(String rawJson) {
        try {
            return json.readValue(rawJson, GroupSummaryJson.class);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    public record GroupSummaryJson(
            @Nullable String module,
            @Nullable String title,
            @Nullable String summary,
            @Nullable List<String> components,
            @Nullable List<String> rules) {}

    public record GeneratedDocSetJson(@Nullable List<GeneratedFileJson> files) {}

    public record GeneratedFileJson(@Nullable String path, @Nullable String content) {}

    private record RunInputHashJson(@Nullable String hash) {}
}
