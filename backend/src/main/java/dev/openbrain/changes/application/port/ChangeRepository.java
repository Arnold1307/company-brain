package dev.openbrain.changes.application.port;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.ChangeId;
import dev.openbrain.changes.ChangeKind;
import dev.openbrain.changes.LiveStage;
import dev.openbrain.changes.application.ChangeFilter;
import dev.openbrain.changes.application.ChangeView;
import dev.openbrain.identity.AccessScope;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public interface ChangeRepository {

    record Candidate(
            SourceId source,
            ChangeKind kind,
            String key,
            Instant occurredAt,
            String author,
            String commit,
            String path,
            @Nullable String version,
            String text) {}

    record UpsertResult(ChangeId id, boolean created, boolean stageChanged) {}

    UpsertResult upsert(Candidate candidate, LiveStage stage, Instant now);

    void setLiveStage(SourceId source, List<String> liveKeys, Instant now);

    Optional<String> activeCommit(SourceId source, String ref);

    List<ChangeView> list(AccessScope scope, ChangeFilter filter);

    Optional<ChangeView> findReadableById(AccessScope scope, ChangeId id);
}
