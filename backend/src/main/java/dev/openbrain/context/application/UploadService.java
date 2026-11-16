package dev.openbrain.context.application;

import org.springframework.stereotype.Service;
import dev.openbrain.context.application.port.UploadRepository;
import dev.openbrain.context.application.port.UploadRepository.StoredUpload;
import dev.openbrain.context.application.port.UploadRepository.UploadSummary;
import dev.openbrain.context.domain.UploadRules;
import dev.openbrain.identity.UserId;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Ad-hoc-Uploads of one Konto. Content lives in PostgreSQL; only the owner can read or delete. */
@Service
public class UploadService {
    private final UploadRepository uploads;

    public UploadService(UploadRepository uploads) { this.uploads = uploads; }

    public long store(UserId owner, @Nullable String rawName, @Nullable String rawContentType, byte[] content) {
        String name = UploadRules.fileName(rawName);
        String type = UploadRules.contentType(rawContentType);
        UploadRules.checkSize(content == null ? 0 : content.length);
        String text = type.equals("application/pdf") ? null : UploadRules.utf8Text(content);
        return uploads.insert(owner, name, type, content, text);
    }

    public Optional<StoredUpload> get(long id, UserId owner) { return uploads.find(id, owner); }

    public List<UploadSummary> listOwn(UserId owner) { return uploads.listOwn(owner); }

    public boolean delete(long id, UserId owner) { return uploads.delete(id, owner); }
}
