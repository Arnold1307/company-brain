package dev.openbrain.context.application.port;

import dev.openbrain.identity.UserId;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public interface UploadRepository {
    long insert(UserId owner, String filename, String contentType, byte[] content, @Nullable String textContent);

    void replaceChunks(long uploadId, UserId owner, List<String> chunks);

    Optional<StoredUpload> find(long id, UserId owner);

    List<UploadSummary> listOwn(UserId owner);

    List<UploadSearchHit> search(UserId owner, String query, int limit);

    boolean delete(long id, UserId owner);

    record StoredUpload(
            long id,
            String filename,
            String contentType,
            long sizeBytes,
            byte[] content,
            @Nullable String textContent,
            int chunkCount) {}

    record UploadSummary(long id, String filename, String contentType, long sizeBytes, int chunkCount) {}

    record UploadSearchHit(long uploadId, String filename, String contentType, String snippet, double rank) {}
}
