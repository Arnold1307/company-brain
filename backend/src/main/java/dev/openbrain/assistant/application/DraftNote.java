package dev.openbrain.assistant.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.ChangeId;
import dev.openbrain.changes.application.ListChanges;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.PromptRef;
import dev.openbrain.proposals.domain.ProposalPathRules;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/** Produces an in-memory note proposal; it has no Git or publish dependency. */
@Service
public final class DraftNote {
    public record Origin(String kind, long id) {}
    public record Request(Origin origin, @Nullable String targetPath) {}
    public record Generated(String title, String content) {}
    public record Draft(String path, String content, String originalContent, CommitSha baseCommit, String title) {}
    public static final class NotReadable extends RuntimeException { private static final long serialVersionUID = 1L; }
    public static final class DraftUnavailable extends RuntimeException { private static final long serialVersionUID = 1L; }

    private final Catalog catalog;
    private final ListChanges changes;
    private final ListFindings findings;
    private final GetChat chats;
    private final ReadDocument documents;
    private final ChatModelGateway ai;
    private final PromptRef prompt;

    public DraftNote(Catalog catalog, ListChanges changes, ListFindings findings, GetChat chats,
            ReadDocument documents, ChatModelGateway ai) {
        this.catalog = catalog;
        this.changes = changes;
        this.findings = findings;
        this.chats = chats;
        this.documents = documents;
        this.ai = ai;
        this.prompt = loadPrompt();
    }

    public Draft draft(AccessScope scope, CurrentUser user, Request request) {
        if (request == null || request.origin() == null || !scope.userId().equals(user.id())
                || !scope.canRead(catalog.vault().id())) throw new NotReadable();
        String sourceText = resolveOrigin(scope, user, request.origin());
        String path = resolvePath(request.targetPath(), sourceText, request.origin());
        SourceId vault = catalog.vault().id();
        DocumentView base;
        String existing = "";
        try {
            base = documents.read(scope, vault, path, RefKind.MAIN);
            existing = render(base);
        } catch (DocumentNotFound missing) {
            try { base = documents.read(scope, vault, "README.md", RefKind.MAIN); }
            catch (RuntimeException unavailable) { throw new DraftUnavailable(); }
        }
        Generated generated;
        try {
            generated = ai.structured(prompt,
                    Map.of("origin", sourceText, "existing", existing, "targetPath", path), Generated.class);
        } catch (RuntimeException unavailable) {
            throw new DraftUnavailable();
        }
        if (generated == null || blank(generated.title()) || blank(generated.content())) throw new DraftUnavailable();
        return new Draft(path, generated.content(), existing, new CommitSha(base.commit()), generated.title());
    }

    private String resolveOrigin(AccessScope scope, CurrentUser user, Origin origin) {
        return switch (origin.kind()) {
            case "FINDING" -> {
                var finding = findings.findById(scope, origin.id()).orElseThrow(NotReadable::new);
                if (!scope.canReadAll(finding.sources())) throw new NotReadable();
                yield "Befund: " + finding.title() + "\n" + finding.text() + "\n" + finding.evidence();
            }
            case "CHANGE" -> {
                var change = changes.findReadableById(scope, new ChangeId(origin.id())).orElseThrow(NotReadable::new);
                yield "Änderung: " + change.text() + "\nPfad: " + change.path() + "\nCommit: " + change.commit();
            }
            case "CHAT" -> chats.get(new ChatId(origin.id()), user.id(), scope)
                    .map(view -> view.messages().stream().map(message -> message.role() + ": " + message.text())
                            .reduce((a, b) -> a + "\n" + b).orElseThrow(NotReadable::new))
                    .orElseThrow(NotReadable::new);
            default -> throw new NotReadable();
        };
    }

    private String resolvePath(@Nullable String requested, String sourceText, Origin origin) {
        String folder = catalog.vaultSettings().proposalFolder().replaceAll("/+$", "");
        String path = requested == null || requested.isBlank()
                ? folder + "/" + slug(sourceText) + "-" + origin.id() + ".md" : requested;
        if (!path.startsWith(folder + "/") || !ProposalPathRules.check(path).allowed()) throw new NotReadable();
        return path;
    }

    private static String render(DocumentView doc) {
        StringBuilder text = new StringBuilder("# ").append(doc.title()).append("\n\n");
        doc.sections().forEach(section -> {
            if (!section.headingPath().isEmpty()) text.append("## ").append(section.headingPath().getLast()).append("\n\n");
            text.append(section.text()).append("\n\n");
        });
        return text.toString().strip();
    }

    private static String slug(String text) {
        String value = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9äöüß]+", "-").replaceAll("^-|-$", "");
        if (value.isBlank()) return "vorschlag";
        return value.substring(0, Math.min(50, value.length()));
    }

    private static boolean blank(@Nullable String value) { return value == null || value.isBlank(); }

    private static PromptRef loadPrompt() {
        try (InputStream in = new ClassPathResource("prompts/draft-note.v1.md").getInputStream()) {
            return new PromptRef("draft-note-v1", new String(in.readAllBytes(), StandardCharsets.UTF_8).strip());
        } catch (IOException e) {
            throw new IllegalStateException("Missing trusted draft prompt", e);
        }
    }
}
