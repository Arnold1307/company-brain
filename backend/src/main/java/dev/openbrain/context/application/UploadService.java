package dev.openbrain.context.application;

import dev.openbrain.context.application.port.PdfTextExtractor;
import dev.openbrain.context.application.port.UploadRepository;
import dev.openbrain.context.application.port.UploadRepository.StoredUpload;
import dev.openbrain.context.application.port.UploadRepository.UploadSearchHit;
import dev.openbrain.context.application.port.UploadRepository.UploadSummary;
import dev.openbrain.context.domain.UploadChunker;
import dev.openbrain.context.domain.UploadRules;
import dev.openbrain.identity.UserId;
import dev.openbrain.platform.SecretScanner;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/** Ad-hoc-Uploads of one Konto: extracts text (including PDFs), masks secrets, chunks for search, owner-only. */
@Service
public class UploadService {
    static final int DEFAULT_SEARCH_LIMIT = 20;

    private final UploadRepository uploads;
    private final PdfTextExtractor pdfExtractor;
    private final SecretScanner secrets;

    public UploadService(UploadRepository uploads, PdfTextExtractor pdfExtractor, SecretScanner secrets) {
        this.uploads = uploads;
        this.pdfExtractor = pdfExtractor;
        this.secrets = secrets;
    }

    /** Stores an upload, extracts & masks text (also from PDFs), and indexes searchable chunks. */
    public long store(UserId owner, @Nullable String rawName, @Nullable String rawContentType, byte[] content) {
        String name = UploadRules.fileName(rawName);
        String type = UploadRules.contentType(rawContentType);
        UploadRules.checkSize(content == null ? 0 : content.length);
        String extracted = type.equals("application/pdf")
                ? pdfExtractor.extract(content)
                : UploadRules.utf8Text(content);
        String maskedText = extracted.isBlank() ? null : secrets.mask(extracted);
        long id = uploads.insert(owner, name, type, content, maskedText);
        List<String> chunks = UploadChunker.chunk(maskedText);
        uploads.replaceChunks(id, owner, chunks);
        return id;
    }

    public Optional<StoredUpload> get(long id, UserId owner) { return uploads.find(id, owner); }

    public List<UploadSummary> listOwn(UserId owner) { return uploads.listOwn(owner); }

    /** Searches only the caller's own uploaded documents. */
    public List<UploadSearchHit> search(UserId owner, @Nullable String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        return uploads.search(owner, query.strip(), DEFAULT_SEARCH_LIMIT);
    }

    public boolean delete(long id, UserId owner) { return uploads.delete(id, owner); }
}
