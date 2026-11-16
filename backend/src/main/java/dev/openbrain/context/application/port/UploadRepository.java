package dev.openbrain.context.application.port;

import dev.openbrain.identity.UserId;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

public interface UploadRepository {
    long insert(UserId owner, String filename, String contentType, byte[] content, @Nullable String textContent);

    Optional<StoredUpload> find(long id, UserId owner);

    List<UploadSummary> listOwn(UserId owner);

    boolean delete(long id, UserId owner);

    record StoredUpload(long id, String filename, String contentType, long sizeBytes, byte[] content) {}

    record UploadSummary(long id, String filename, String contentType, long sizeBytes) {}
}
