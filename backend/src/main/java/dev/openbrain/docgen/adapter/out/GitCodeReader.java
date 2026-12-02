package dev.openbrain.docgen.adapter.out;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.docgen.application.port.CodeReader;
import dev.openbrain.docgen.domain.DocGenException;
import dev.openbrain.docgen.domain.DocGrouping;
import dev.openbrain.ingestion.PathGlob;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/** Reads explicitly enabled {@code codePaths} from a project's Git clone within strict count and byte limits. */
public final class GitCodeReader implements CodeReader {

    private final GitRepositoryReader git;

    public GitCodeReader(GitRepositoryReader git) {
        this.git = git;
    }

    @Override
    public CodeSnapshot read(ProjectSource project) {
        if (project.codePaths().isEmpty()) {
            throw new DocGenException(
                    DocGenException.Code.DOCGEN_CODE_DISABLED,
                    "Für dieses Projekt sind keine Code-Pfade für Doku freigeschaltet.");
        }
        CommitSha commit = git.fetch(project, project.developBranch())
                .orElseThrow(() -> new DocGenException(
                        DocGenException.Code.DOCGEN_NOT_FOUND,
                        "Entwicklungs-Branch " + project.developBranch() + " wurde nicht gefunden."));

        List<Pattern> matchers = project.codePaths().stream()
                .filter(p -> p != null && !p.isBlank())
                .map(PathGlob::toRegex)
                .toList();
        List<String> selected = git.listPaths(project, commit).stream()
                .filter(path -> matchers.stream().anyMatch(m -> m.matcher(path).matches()))
                .sorted(Comparator.naturalOrder())
                .toList();

        if (selected.size() > DocGrouping.MAX_FILES) {
            throw new DocGenException(
                    DocGenException.Code.DOCGEN_TOO_LARGE,
                    "Zu viele Code-Dateien (" + selected.size() + " > " + DocGrouping.MAX_FILES + ").");
        }

        List<CodeFile> files = new ArrayList<>();
        long totalBytes = 0;
        for (String path : selected) {
            Optional<String> content = git.readTextFile(project, commit, path);
            if (content.isEmpty()) {
                continue;
            }
            String text = content.get();
            totalBytes += text.getBytes(StandardCharsets.UTF_8).length;
            if (totalBytes > DocGrouping.MAX_TOTAL_BYTES) {
                throw new DocGenException(
                        DocGenException.Code.DOCGEN_TOO_LARGE,
                        "Code-Umfang überschreitet das Limit von 2 MB.");
            }
            files.add(new CodeFile(path, text, DocGrouping.sha256(text)));
        }
        return new CodeSnapshot(commit, files);
    }

    @Override
    public List<String> commitSubjectsBetween(ProjectSource project, CommitSha base, CommitSha head, int limit) {
        return git.commitSubjectsBetween(project, base, head, project.codePaths(), limit);
    }
}
