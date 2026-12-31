package dev.openbrain.docgen.application;

import dev.openbrain.docgen.application.port.DocRunStore;
import dev.openbrain.docgen.application.port.DocTarget;
import dev.openbrain.docgen.domain.DocGenException;
import dev.openbrain.docgen.domain.DocRun;
import dev.openbrain.docgen.domain.DocRunId;
import dev.openbrain.docgen.domain.DocRunStatus;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Publishes or exports a completed documentation run via a registered {@link DocTarget}. */
public final class PublishDocRun {

    private final DocRunStore store;
    private final Map<String, DocTarget> targets;

    public PublishDocRun(DocRunStore store, List<DocTarget> targets) {
        this.store = store;
        Map<String, DocTarget> map = new LinkedHashMap<>();
        for (DocTarget target : targets) {
            map.put(target.kind().toUpperCase(Locale.ROOT), target);
        }
        this.targets = Map.copyOf(map);
    }

    public DocTarget.PublishOutcome publish(
            AccessScope scope,
            CurrentUser user,
            DocRunId id,
            String targetKind,
            Map<String, String> options) {
        DocRun run = store.findById(id)
                .filter(r -> scope.canRead(r.sourceId()))
                .orElseThrow(() -> new DocGenException(DocGenException.Code.DOCGEN_NOT_FOUND, "Doku-Lauf nicht gefunden."));
        if (run.status() != DocRunStatus.DONE) {
            throw new DocGenException(
                    DocGenException.Code.DOCGEN_NOT_READY,
                    "Der Doku-Lauf ist noch nicht abgeschlossen.");
        }
        DocTarget target = targets.get(targetKind.strip().toUpperCase(Locale.ROOT));
        if (target == null) {
            throw new IllegalArgumentException("Unbekanntes Doku-Ziel: " + targetKind);
        }
        DocTarget.PublishOutcome outcome = target.publish(scope, user, run, options);
        if (outcome instanceof DocTarget.Conflicts conflicts) {
            throw new DocGenException(
                    DocGenException.Code.DOCGEN_CONFLICT,
                    "Im Zielordner liegen manuell gepflegte Notizen, die nicht überschrieben werden.",
                    conflicts.paths());
        }
        return outcome;
    }

    public DocTarget.Download exportZip(AccessScope scope, CurrentUser user, DocRunId id) {
        DocTarget.PublishOutcome outcome = publish(scope, user, id, "ZIP", Map.of());
        if (outcome instanceof DocTarget.Download download) {
            return download;
        }
        throw new IllegalStateException("ZIP target did not return a download");
    }
}
