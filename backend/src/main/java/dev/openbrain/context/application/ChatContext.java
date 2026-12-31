package dev.openbrain.context.application;

import dev.openbrain.context.application.port.UploadRepository.StoredUpload;
import dev.openbrain.context.domain.UploadRules;
import dev.openbrain.identity.UserId;
import java.util.Optional;
import org.springframework.stereotype.Service;

/**
 * Renders a circle or an upload as plain text for the chat prompt. The caller escapes the text before it reaches the
 * model. Visibility is decided here: a circle must be owned or shared with the viewer, an upload must be owned.
 */
@Service
public class ChatContext {
    private final CircleService circles;
    private final UploadService uploads;

    public ChatContext(CircleService circles, UploadService uploads) {
        this.circles = circles;
        this.uploads = uploads;
    }

    public Optional<String> circleText(long circleId, UserId viewer) {
        return circles.get(circleId, viewer).map(circle -> {
            StringBuilder text = new StringBuilder("Kontext-Zirkel: ").append(circle.name()).append('\n');
            if (circle.description() != null) text.append(circle.description()).append('\n');
            for (CircleView.ItemView item : circle.items()) {
                if (!item.active()) continue;
                text.append("- [").append(item.type()).append("] ").append(item.name()).append(": ")
                        .append(item.payload()).append('\n');
            }
            return text.toString();
        });
    }

    /** Extracted text of a text or PDF upload owned by the viewer. */
    public Optional<String> uploadText(long uploadId, UserId owner) {
        return uploads.get(uploadId, owner)
                .flatMap(ChatContext::extractOrEmpty)
                .map(text -> "Datei: " + text);
    }

    private static Optional<String> extractOrEmpty(StoredUpload stored) {
        if (stored.textContent() != null && !stored.textContent().isBlank()) {
            return Optional.of(stored.filename() + "\n" + stored.textContent());
        }
        if ("application/pdf".equals(stored.contentType())) {
            return Optional.empty();
        }
        try {
            return Optional.of(stored.filename() + "\n" + UploadRules.utf8Text(stored.content()));
        } catch (UploadRules.InvalidUpload notText) {
            return Optional.empty();
        }
    }
}
