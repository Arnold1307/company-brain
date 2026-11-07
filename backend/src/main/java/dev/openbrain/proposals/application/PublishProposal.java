package dev.openbrain.proposals.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.GitLabIdentity;
import dev.openbrain.identity.GitLabProposalAccess;
import dev.openbrain.identity.PatVault;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.proposals.application.port.ProposalRepository;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.proposals.GitIdentity;
import dev.openbrain.proposals.ProposalCommit;
import dev.openbrain.proposals.application.port.VaultProposalPublisher;
import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Checks scope and write rights before handling submitted content or asking the publisher to write. */
public final class PublishProposal {
    private static final Logger LOG = LoggerFactory.getLogger(PublishProposal.class);

    public record Request(String title, String content, @Nullable String path, CommitSha baseCommit, @Nullable String origin) {}
    public record Receipt(long id, String branch, String path, String commit) {}

    private final Catalog catalog;
    private final GitLabProposalAccess connection;
    private final PatVault pats;
    private final VaultProposalPublisher publisher;
    private final SecretScanner scanner;
    private final Clock clock;
    private final ReadDocument readDocument;
    private final ProposalRepository proposals;

    public PublishProposal(Catalog catalog, GitLabProposalAccess connection, PatVault pats,
            VaultProposalPublisher publisher, SecretScanner scanner, Clock clock, ReadDocument readDocument,
            ProposalRepository proposals) {
        this.catalog = catalog; this.connection = connection; this.pats = pats;
        this.publisher = publisher; this.scanner = scanner; this.clock = clock;
        this.readDocument = readDocument; this.proposals = proposals;
    }

    public Receipt publish(AccessScope scope, CurrentUser user, Request request) {
        if (!scope.userId().equals(user.id()) || !scope.canRead(catalog.vault().id())) {
            throw new ProposalFailure(ProposalFailure.Code.VAULT_ACCESS_REQUIRED);
        }
        if (!connection.canPropose(user.id())) throw new ProposalFailure(ProposalFailure.Code.NO_WRITE_RIGHTS);
        if (request == null || request.content() == null || request.title() == null || request.baseCommit() == null)
            throw new IllegalArgumentException("invalid proposal request");
        var hits = scanner.scan(request.content());
        if (!hits.isEmpty()) throw new ProposalFailure(ProposalFailure.Code.SECRET_FOUND, lineAt(request.content(), hits.getFirst().start()));

        String slug = slug(request.title());
        String shortId = UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        String folder = catalog.vaultSettings().proposalFolder().replaceAll("/+$", "");
        String path = request.path() == null || request.path().isBlank()
                ? folder + "/" + slug + "-" + shortId + ".md" : request.path();
        var checked = dev.openbrain.proposals.ProposalPathRules.check(path);
        if (!checked.allowed() || !path.startsWith(folder + "/") || !path.matches("[A-Za-z0-9][A-Za-z0-9._/-]{0,239}"))
            throw new ProposalFailure(ProposalFailure.Code.PATH_FORBIDDEN);

        GitLabIdentity identity = pats.identityOf(user.id()).orElseThrow(() -> new ProposalFailure(ProposalFailure.Code.NO_WRITE_RIGHTS));
        boolean isNew;
        try {
            readDocument.read(scope, catalog.vault().id(), path, RefKind.MAIN);
            isNew = false;
        } catch (DocumentNotFound missing) {
            isNew = true;
        }
        String content = isNew ? frontmatter(request.title(), request.content()) : preserveNewlines(request.content());
        // The namespace is the requester's own GitLab username from the vault identity, never a value from the request.
        String owner = identity.username().toLowerCase(Locale.ROOT);
        String branch = "open-brain/" + owner + "/" + slug + "-" + shortId;
        String origin = request.origin() == null ? "" : request.origin();
        var result = publisher.publish(new ProposalCommit(pats.patOf(user.id()),
                new GitIdentity(user.name(), user.email()), owner, branch, path, content, request.baseCommit(),
                request.title(), "Vorschlag aus Open Brain", originTrailer(origin, user.id().value())));
        if (result instanceof VaultProposalPublisher.Published p) {
            var saved = proposals.save(user.id(), path, p.branch(), request.baseCommit(), p.commit(),
                    origin);
            return new Receipt(saved.id(), p.branch(), path, p.commit().value());
        }
        if (result instanceof VaultProposalPublisher.BaseChanged) throw new ProposalFailure(ProposalFailure.Code.BASE_CHANGED);
        if (result instanceof VaultProposalPublisher.BranchExists) throw new ProposalFailure(ProposalFailure.Code.BRANCH_EXISTS);
        if (result instanceof VaultProposalPublisher.PushDenied denied) {
            // The reason is git's scrubbed message; it is logged for operators and never returned to the browser.
            LOG.warn("Vault refused proposal branch {}: {}", denied.branch(), denied.reason());
        }
        throw new ProposalFailure(ProposalFailure.Code.PUSH_DENIED);
    }

    private String frontmatter(String title, String body) {
        String normalized = body.replace("\r\n", "\n").replace('\r', '\n');
        String newline = newline(body);
        String note = "---\n" + "title: \"" + title.replace("\\", "\\\\").replace("\"", "\\\"") + "\"\n"
                + "created: " + LocalDate.now(clock) + "\n---\n\n" + normalized;
        return newline.equals("\n") ? note : note.replace("\n", newline);
    }
    private static String preserveNewlines(String body) {
        String normalized = body.replace("\r\n", "\n").replace('\r', '\n');
        return newline(body).equals("\n") ? normalized : normalized.replace("\n", newline(body));
    }
    private static String newline(String body) { return body.contains("\r\n") ? "\r\n" : body.contains("\r") ? "\r" : "\n"; }
    private static String originTrailer(String origin, long userId) {
        if (origin == null || !origin.matches("[a-z][a-z0-9-]{0,30}/[A-Za-z0-9._-]{1,100}"))
            return "open-brain/" + userId;
        return origin;
    }
    private static String slug(String title) {
        String value = Normalizer.normalize(title, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
        if (value.isBlank()) value = "vorschlag";
        return value.substring(0, Math.min(60, value.length()));
    }
    private static int lineAt(String text, int offset) {
        return 1 + (int) text.substring(0, Math.min(offset, text.length())).chars().filter(c -> c == '\n').count();
    }
}
