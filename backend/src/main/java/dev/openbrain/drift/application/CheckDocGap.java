package dev.openbrain.drift.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.drift.adapter.out.FindingJdbcRepository;
import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.FindingType;
import dev.openbrain.drift.domain.Fingerprint;
import dev.openbrain.drift.domain.SearchedArea;
import dev.openbrain.ingestion.events.SnapshotActivated;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/** Deterministically compares project paths and proposes one documentation-gap finding when code moved alone. */
@Service
public class CheckDocGap {

    private final Catalog catalog;
    private final GitRepositoryReader git;
    private final FindingJdbcRepository findings;

    public CheckDocGap(Catalog catalog, GitRepositoryReader git, FindingJdbcRepository findings) {
        this.catalog = catalog;
        this.git = git;
        this.findings = findings;
    }

    public void onSnapshot(SnapshotActivated event) {
        if (event.ref() != RefKind.DEVELOP && event.ref() != RefKind.LIVE) return;
        Optional<ProjectSource> project = catalog.projects().stream()
                .filter(p -> p.ref().id().equals(event.source()))
                .findFirst();
        if (project.isEmpty()) return;

        ProjectSource source = project.get();
        Optional<CommitSha> live = event.ref() == RefKind.LIVE
                ? Optional.of(event.commit())
                : git.fetch(source, source.liveBranch());
        Optional<CommitSha> develop = event.ref() == RefKind.DEVELOP
                ? Optional.of(event.commit())
                : git.fetch(source, source.developBranch());
        if (live.isEmpty() || develop.isEmpty()) return;

        List<String> changed = git.changedPaths(source, live.get(), develop.get());
        List<String> relevant = changed.stream().filter(path -> !ignored(source, path)).toList();
        boolean codeChanged = relevant.stream().anyMatch(path -> !isDocumentation(source, path));
        boolean docsChanged = relevant.stream().anyMatch(path -> isDocumentation(source, path));
        String fingerprint = codeChanged && !docsChanged
                ? Fingerprint.ofDocGap(source.ref().id(), live.get().value()).value()
                : null;
        findings.resolveDocGaps(source.ref().id(), fingerprint);
        if (fingerprint == null) return;

        findings.upsertSystem(new NewFinding(
                FindingType.DOKU_NICHT_GEPFLEGT,
                java.util.Set.of(source.ref().id()),
                new Fingerprint(fingerprint),
                FindingOrigin.NEU,
                "Dokumentation für neue Änderungen prüfen",
                "Zwischen Entwicklungs- und Live-Stand haben sich Dateien außerhalb der Dokumentation geändert.",
                List.of(new SearchedArea(source.ref().id(), relevant, List.of())),
                null));
        findings.reopenDocGap(source.ref().id(), fingerprint);
    }

    private static boolean isDocumentation(ProjectSource source, String path) {
        if (path.equals(source.changelog()) || path.equals(source.readme())) return true;
        return source.docs().stream().anyMatch(doc -> path.equals(doc) || path.startsWith(doc.endsWith("/") ? doc : doc + "/"));
    }

    private static boolean ignored(ProjectSource source, String path) {
        for (String glob : source.driftIgnorePaths()) {
            if (Pattern.matches(toRegex(glob), path)) return true;
        }
        return false;
    }

    private static String toRegex(String glob) {
        StringBuilder result = new StringBuilder("^");
        for (int i = 0; i < glob.length(); i++) {
            char c = glob.charAt(i);
            if (c == '*' && i + 1 < glob.length() && glob.charAt(i + 1) == '*') {
                result.append(".*");
                i++;
            } else if (c == '*') {
                result.append("[^/]*");
            } else if (c == '?') {
                result.append("[^/]");
            } else {
                result.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return result.append('$').toString();
    }
}
