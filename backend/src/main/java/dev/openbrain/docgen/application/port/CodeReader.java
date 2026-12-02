package dev.openbrain.docgen.application.port;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import java.util.List;

/** Reads explicitly enabled code paths for documentation generation. */
public interface CodeReader {

    record CodeFile(String path, String content, String contentHash) {}

    record CodeSnapshot(CommitSha commit, List<CodeFile> files) {
        public CodeSnapshot {
            files = List.copyOf(files);
        }
    }

    CodeSnapshot read(ProjectSource project);

    List<String> commitSubjectsBetween(ProjectSource project, CommitSha base, CommitSha head, int limit);
}
