package dev.openbrain.ingestion.application.port;

import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.UserId;
import dev.openbrain.ingestion.domain.FilePremise;
import dev.openbrain.ingestion.domain.FilePremiseState;
import dev.openbrain.ingestion.domain.FilePremiseStateChange;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public interface FilePremises {
    long create(SourceId source, RefKind ref, String path, UserId creator, Instant at);

    List<FilePremise> list(AccessScope scope);

    List<FilePremiseStateChange> history(long premiseId);

    Optional<FilePremise> find(long premiseId, AccessScope scope);

    void recordCheck(
            long premiseId, FilePremiseState state, @Nullable String checkedCommit, Instant at, @Nullable String reason);

    boolean delete(long premiseId, UserId creator, AccessScope scope);
}
