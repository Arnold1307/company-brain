package dev.openbrain.docgen.domain;

import java.util.List;

/** One Markdown document produced by a documentation generation run. */
public record DocFile(String path, String content, String contentHash, List<String> sourcePaths) {

    public DocFile {
        sourcePaths = List.copyOf(sourcePaths);
    }
}
