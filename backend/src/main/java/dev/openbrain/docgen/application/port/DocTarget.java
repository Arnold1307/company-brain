package dev.openbrain.docgen.application.port;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.docgen.domain.DocRun;
import java.util.List;
import java.util.Map;

/** Output target for publishing or exporting a completed documentation run. */
public interface DocTarget {

    String kind();

    PublishOutcome publish(AccessScope scope, CurrentUser user, DocRun run, Map<String, String> options);

    sealed interface PublishOutcome permits MergeRequest, Download, Conflicts {}

    record MergeRequest(String branch, String commit, String url) implements PublishOutcome {}

    @SuppressWarnings("ArrayRecordComponent")
    record Download(String filename, byte[] bytes) implements PublishOutcome {}

    record Conflicts(List<String> paths) implements PublishOutcome {
        public Conflicts {
            paths = List.copyOf(paths);
        }
    }
}
