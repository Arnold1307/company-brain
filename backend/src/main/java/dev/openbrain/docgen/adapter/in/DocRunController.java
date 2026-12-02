package dev.openbrain.docgen.adapter.in;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.docgen.application.DiffDocRuns;
import dev.openbrain.docgen.application.GetDocRuns;
import dev.openbrain.docgen.application.PublishDocRun;
import dev.openbrain.docgen.application.RefreshAndRegenerate;
import dev.openbrain.docgen.application.StartDocRun;
import dev.openbrain.docgen.application.port.DocTarget;
import dev.openbrain.docgen.domain.DocDiff;
import dev.openbrain.docgen.domain.DocFile;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.docgen.domain.DocRunId;
import dev.openbrain.docgen.domain.DocTemplate;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Exposes documentation generation, diff, ZIP export, and Vault publishing under {@code /api/doc-runs}. */
@RestController
@RequestMapping("/api/doc-runs")
public class DocRunController {

    private final StartDocRun start;
    private final RefreshAndRegenerate refresh;
    private final GetDocRuns getRuns;
    private final DiffDocRuns diffRuns;
    private final PublishDocRun publishRun;

    public DocRunController(
            StartDocRun start,
            RefreshAndRegenerate refresh,
            GetDocRuns getRuns,
            DiffDocRuns diffRuns,
            PublishDocRun publishRun) {
        this.start = start;
        this.refresh = refresh;
        this.getRuns = getRuns;
        this.diffRuns = diffRuns;
        this.publishRun = publishRun;
    }

    public record StartRequest(long source, @Nullable DocTemplate template, @Nullable String targetFolder) {}

    public record StartedJson(long id) {}

    public record PublishRequest(@Nullable String target, @Nullable String baseCommit) {}

    public record PublishResponseJson(String kind, @Nullable String branch, @Nullable String commit, @Nullable String url) {}

    public record DocRunSummaryJson(
            long id,
            long sourceId,
            String projectPath,
            DocTemplate template,
            String targetFolder,
            String status,
            @Nullable String commit,
            @Nullable Long baseRunId,
            @Nullable String error,
            int maskedSecrets,
            long createdBy,
            Instant createdAt,
            @Nullable Instant finishedAt) {

        static DocRunSummaryJson of(DocRun run) {
            return new DocRunSummaryJson(
                    run.id().value(),
                    run.sourceId().value(),
                    run.projectPath(),
                    run.template(),
                    run.targetFolder(),
                    run.status().name(),
                    run.commit() == null ? null : run.commit().value(),
                    run.baseRunId() == null ? null : run.baseRunId().value(),
                    run.error(),
                    run.maskedSecrets(),
                    run.createdBy(),
                    run.createdAt(),
                    run.finishedAt());
        }
    }

    public record DocRunDetailJson(
            long id,
            long sourceId,
            String projectPath,
            DocTemplate template,
            String targetFolder,
            String status,
            @Nullable String commit,
            @Nullable Long baseRunId,
            @Nullable String error,
            int maskedSecrets,
            long createdBy,
            Instant createdAt,
            @Nullable Instant finishedAt,
            List<DocFile> files) {

        static DocRunDetailJson of(DocRun run) {
            return new DocRunDetailJson(
                    run.id().value(),
                    run.sourceId().value(),
                    run.projectPath(),
                    run.template(),
                    run.targetFolder(),
                    run.status().name(),
                    run.commit() == null ? null : run.commit().value(),
                    run.baseRunId() == null ? null : run.baseRunId().value(),
                    run.error(),
                    run.maskedSecrets(),
                    run.createdBy(),
                    run.createdAt(),
                    run.finishedAt(),
                    run.files());
        }
    }

    public record DocDiffJson(
            @Nullable Long base,
            long head,
            @Nullable String baseCommit,
            @Nullable String headCommit,
            List<String> codeCommits,
            List<DocDiff.FileChange> files) {

        static DocDiffJson of(DocDiff diff) {
            return new DocDiffJson(
                    diff.base() == null ? null : diff.base().value(),
                    diff.head().value(),
                    diff.baseCommit() == null ? null : diff.baseCommit().value(),
                    diff.headCommit() == null ? null : diff.headCommit().value(),
                    diff.codeCommits(),
                    diff.files());
        }
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    StartedJson start(AccessScope scope, CurrentUser user, @RequestBody StartRequest body) {
        DocTemplate template = body.template() == null ? DocTemplate.SPEC : body.template();
        DocRunId id = start.start(scope, user, new SourceId(body.source()), template, body.targetFolder());
        return new StartedJson(id.value());
    }

    @PostMapping("/refresh")
    @ResponseStatus(HttpStatus.ACCEPTED)
    StartedJson refresh(AccessScope scope, CurrentUser user, @RequestBody StartRequest body) {
        DocTemplate template = body.template() == null ? DocTemplate.SPEC : body.template();
        DocRunId id = refresh.run(scope, user, new SourceId(body.source()), template, body.targetFolder());
        return new StartedJson(id.value());
    }

    @GetMapping
    List<DocRunSummaryJson> list(
            AccessScope scope, @RequestParam(name = "source", required = false) @Nullable Long source) {
        SourceId filter = source == null ? null : new SourceId(source);
        return getRuns.list(scope, filter).stream().map(DocRunSummaryJson::of).toList();
    }

    @GetMapping("/{id}")
    DocRunDetailJson get(AccessScope scope, @PathVariable("id") long id) {
        return DocRunDetailJson.of(getRuns.get(scope, new DocRunId(id)));
    }

    @GetMapping("/{id}/diff")
    DocDiffJson diff(AccessScope scope, @PathVariable("id") long id) {
        return DocDiffJson.of(diffRuns.diff(scope, new DocRunId(id)));
    }

    @GetMapping("/{id}/export.zip")
    ResponseEntity<byte[]> exportZip(AccessScope scope, CurrentUser user, @PathVariable("id") long id) {
        DocTarget.Download download = publishRun.exportZip(scope, user, new DocRunId(id));
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
        headers.setContentDisposition(ContentDisposition.attachment().filename(download.filename()).build());
        return ResponseEntity.ok().headers(headers).body(download.bytes());
    }

    @PostMapping("/{id}/publish")
    PublishResponseJson publish(
            AccessScope scope,
            CurrentUser user,
            @PathVariable("id") long id,
            @RequestBody(required = false) @Nullable PublishRequest body) {
        String target = body == null || body.target() == null || body.target().isBlank() ? "VAULT" : body.target();
        Map<String, String> options = body != null && body.baseCommit() != null && !body.baseCommit().isBlank()
                ? Map.of("baseCommit", body.baseCommit().strip())
                : Map.of();
        DocTarget.PublishOutcome outcome = publishRun.publish(scope, user, new DocRunId(id), target, options);
        return switch (outcome) {
            case DocTarget.MergeRequest mr -> new PublishResponseJson("VAULT", mr.branch(), mr.commit(), mr.url());
            case DocTarget.Download d -> new PublishResponseJson("ZIP", null, null, null);
            case DocTarget.Conflicts c -> throw new IllegalStateException("Conflicts should throw DocGenException");
        };
    }
}
