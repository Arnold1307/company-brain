package dev.openbrain.assistant.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.changes.ChangeId;
import dev.openbrain.changes.application.ListChanges;
import dev.openbrain.drift.application.ListFindings;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.ingestion.application.port.GitRepositoryReader;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.PromptRef;
import dev.openbrain.proposals.ProposalPathRules;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

/**
 * Produces an in-memory proposal for one note; it has no Git push or publish dependency. A new note gets a full body. An
 * existing note is changed only in the sections the model names, and the rest of the file is kept byte for byte.
 */
@Service
public final class DraftNote {
    public record Origin(String kind, long id) {}
    public record Request(Origin origin, @Nullable String targetPath) {}
    /** One section of an existing note: its exact heading text and the new body below the heading. */
    public record SectionAnswer(@Nullable String heading, @Nullable String content) {}
    /** Model answer: {@code content} for a new note, {@code sections} for an existing note. */
    public record Generated(String title, @Nullable String content, @Nullable List<SectionAnswer> sections) {}
    /** {@code originalContent} is the stored file (empty for a new note) so the editor can show what changed. */
    public record Draft(String path, String content, String originalContent, CommitSha baseCommit, String title) {}

    public static final class NotReadable extends RuntimeException { private static final long serialVersionUID = 1L; }
    public static final class PathForbidden extends RuntimeException { private static final long serialVersionUID = 1L; }
    /** The model's answer named sections that do not exist or changed parts that were not meant to change. */
    public static final class DraftRejected extends RuntimeException { private static final long serialVersionUID = 1L; }
    public static final class DraftUnavailable extends RuntimeException { private static final long serialVersionUID = 1L; }

    private final CatalogHolder catalogHolder;
    private final ListChanges changes;
    private final ListFindings findings;
    private final GetChat chats;
    private final ReadDocument documents;
    private final GitRepositoryReader repository;
    private final ChatModelGateway ai;
    private final PromptRef prompt;

    public DraftNote(CatalogHolder catalogHolder, ListChanges changes, ListFindings findings, GetChat chats,
            ReadDocument documents, GitRepositoryReader repository, ChatModelGateway ai) {
        this.catalogHolder = catalogHolder;
        this.changes = changes;
        this.findings = findings;
        this.chats = chats;
        this.documents = documents;
        this.repository = repository;
        this.ai = ai;
        this.prompt = loadPrompt();
    }

    public Draft draft(AccessScope scope, CurrentUser user, Request request) {
        Catalog catalog = catalogHolder.require();
        if (request == null || request.origin() == null || !scope.userId().equals(user.id())
                || !scope.canRead(catalog.vault().id())) throw new NotReadable();
        String sourceText = resolveOrigin(scope, user, request.origin());
        SourceId vault = catalog.vault().id();
        String path = resolvePath(catalog, request.targetPath(), sourceText, request.origin());
        DocumentView existing = existingNote(scope, vault, path);
        String original = "";
        CommitSha base;
        if (existing != null) {
            original = storedText(catalog, existing);
            base = new CommitSha(existing.commit());
        } else {
            // Like the publisher: a new note is created in the proposal folder only.
            if (!path.startsWith(proposalFolder(catalog) + "/")) throw new PathForbidden();
            base = baseCommit(scope, vault);
        }
        Generated generated = generate(path, sourceText, original, existing != null);
        if (blank(generated.title())) throw new DraftUnavailable();
        String content = existing == null ? newNote(generated) : editExisting(original, generated);
        return new Draft(path, content, original, base, generated.title());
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

    /** The path policy is {@link ProposalPathRules}; the proposal folder only decides where a new note goes. */
    private String resolvePath(Catalog catalog, @Nullable String requested, String sourceText, Origin origin) {
        String path = requested == null || requested.isBlank()
                ? proposalFolder(catalog) + "/" + slug(sourceText) + "-" + origin.id() + ".md" : requested.strip();
        if (!ProposalPathRules.check(path).allowed()) throw new PathForbidden();
        return path;
    }

    private @Nullable DocumentView existingNote(AccessScope scope, SourceId vault, String path) {
        try {
            return documents.read(scope, vault, path, RefKind.MAIN);
        } catch (DocumentNotFound missing) {
            return null;
        }
    }

    /** The file as stored at the snapshot commit, so unrelated lines and frontmatter survive the splice. */
    private String storedText(Catalog catalog, DocumentView note) {
        try {
            return repository.readFile(vaultProject(catalog), new CommitSha(note.commit()), note.path())
                    .orElseThrow(DraftUnavailable::new);
        } catch (RuntimeException unavailable) {
            throw new DraftUnavailable();
        }
    }

    private CommitSha baseCommit(AccessScope scope, SourceId vault) {
        try {
            return new CommitSha(documents.read(scope, vault, "README.md", RefKind.MAIN).commit());
        } catch (RuntimeException unavailable) {
            throw new DraftUnavailable();
        }
    }

    private Generated generate(String path, String sourceText, String original, boolean existing) {
        String headings = existing ? String.join("\n", NoteSplicer.headingTitles(original)) : "";
        Generated generated;
        try {
            generated = ai.structured(prompt, Map.of("origin", sourceText, "existing", original,
                    "targetPath", path, "headings", headings), Generated.class);
        } catch (RuntimeException unavailable) {
            throw new DraftUnavailable();
        }
        if (generated == null) throw new DraftUnavailable();
        return generated;
    }

    private String newNote(Generated generated) {
        String body = generated.content();
        if (body == null || body.isBlank()) throw new DraftUnavailable();
        // The publisher writes the frontmatter; a body that starts its own block would stack two.
        if (body.stripLeading().lines().findFirst().orElse("").stripTrailing().equals("---")) throw new DraftRejected();
        return body.strip() + "\n";
    }

    private String editExisting(String original, Generated generated) {
        List<SectionAnswer> answers = generated.sections();
        if (answers == null || answers.isEmpty()) throw new DraftRejected();
        List<NoteSplicer.Edit> edits = new java.util.ArrayList<>();
        for (SectionAnswer answer : answers) {
            if (answer == null || answer.heading() == null || answer.content() == null) throw new DraftRejected();
            edits.add(new NoteSplicer.Edit(answer.heading(), answer.content()));
        }
        try {
            return NoteSplicer.splice(original, edits);
        } catch (NoteSplicer.Rejected reason) {
            throw new DraftRejected();
        }
    }

    private String proposalFolder(Catalog catalog) {
        return catalog.vaultSettings().proposalFolder().replaceAll("/+$", "");
    }

    private ProjectSource vaultProject(Catalog catalog) {
        var settings = catalog.vaultSettings();
        SourceRef vault = catalog.vault();
        return new ProjectSource(vault, "Vault", settings.mainBranch(), settings.mainBranch(), "", "",
                settings.include(), List.of(), List.of(), List.of());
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
