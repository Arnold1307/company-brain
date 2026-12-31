package dev.openbrain.docgen.application;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.docgen.application.port.CodeReader;
import dev.openbrain.docgen.application.port.DocRunStore;
import dev.openbrain.docgen.domain.DocDiff;
import dev.openbrain.docgen.domain.DocGenException;
import dev.openbrain.docgen.domain.DocGrouping;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.docgen.domain.DocRunId;
import dev.openbrain.docgen.domain.DocRunStatus;
import dev.openbrain.identity.AccessScope;
import java.util.List;

/** Computes the documentation and code-commit difference between a completed run and its base run. */
public final class DiffDocRuns {

    private static final int MAX_COMMITS = 50;

    private final CatalogHolder catalogHolder;
    private final DocRunStore store;
    private final CodeReader codeReader;

    public DiffDocRuns(CatalogHolder catalogHolder, DocRunStore store, CodeReader codeReader) {
        this.catalogHolder = catalogHolder;
        this.store = store;
        this.codeReader = codeReader;
    }

    public DocDiff diff(AccessScope scope, DocRunId headId) {
        DocRun head = store.findById(headId)
                .filter(run -> scope.canRead(run.sourceId()))
                .orElseThrow(() -> new DocGenException(DocGenException.Code.DOCGEN_NOT_FOUND, "Doku-Lauf nicht gefunden."));
        if (head.status() != DocRunStatus.DONE) {
            throw new DocGenException(
                    DocGenException.Code.DOCGEN_NOT_READY,
                    "Der Doku-Lauf ist noch nicht abgeschlossen.");
        }
        DocRun base = head.baseRunId() == null
                ? null
                : store.findById(head.baseRunId())
                        .filter(run -> run.status() == DocRunStatus.DONE)
                        .orElse(null);

        List<String> codeCommits = List.of();
        if (base != null && base.commit() != null && head.commit() != null && !base.commit().equals(head.commit())) {
            ProjectSource project = catalogHolder.current()
                    .flatMap(c -> c.projects().stream()
                            .filter(p -> p.ref().id().equals(head.sourceId()))
                            .findFirst())
                    .orElse(null);
            if (project != null) {
                codeCommits = codeReader.commitSubjectsBetween(project, base.commit(), head.commit(), MAX_COMMITS);
            }
        }
        return DocGrouping.computeDiff(base, head, codeCommits);
    }
}
