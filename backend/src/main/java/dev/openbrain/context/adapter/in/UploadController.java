package dev.openbrain.context.adapter.in;

import dev.openbrain.context.application.UploadService;
import dev.openbrain.context.application.port.UploadRepository.StoredUpload;
import dev.openbrain.context.application.port.UploadRepository.UploadSearchHit;
import dev.openbrain.context.application.port.UploadRepository.UploadSummary;
import dev.openbrain.context.domain.UploadRules.InvalidUpload;
import dev.openbrain.identity.CurrentUser;
import java.io.IOException;
import java.util.List;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/context/uploads")
class UploadController {
    private final UploadService uploads;

    UploadController(UploadService uploads) { this.uploads = uploads; }

    record IdJson(long id) {}

    @GetMapping
    List<UploadSummary> list(CurrentUser user) { return uploads.listOwn(user.id()); }

    @GetMapping("/search")
    List<UploadSearchHit> search(
            CurrentUser user, @RequestParam(name = "q", defaultValue = "") String query) {
        return uploads.search(user.id(), query);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    ResponseEntity<?> upload(@RequestParam("file") MultipartFile file, CurrentUser user) throws IOException {
        try {
            long id = uploads.store(user.id(), file.getOriginalFilename(), file.getContentType(), file.getBytes());
            return ResponseEntity.status(HttpStatus.CREATED).body(new IdJson(id));
        } catch (InvalidUpload invalid) {
            return ResponseEntity.badRequest().body(invalid.getMessage());
        }
    }

    @GetMapping("/{id}/content")
    ResponseEntity<byte[]> content(@PathVariable long id, CurrentUser user) {
        return uploads.get(id, user.id())
                .map(UploadController::download)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    ResponseEntity<Void> delete(@PathVariable long id, CurrentUser user) {
        return uploads.delete(id, user.id()) ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    private static ResponseEntity<byte[]> download(StoredUpload stored) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(stored.filename()).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.parseMediaType(stored.contentType()))
                .body(stored.content());
    }
}
