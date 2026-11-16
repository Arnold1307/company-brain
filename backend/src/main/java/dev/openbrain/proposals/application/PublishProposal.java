package dev.openbrain.proposals.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.GitLabIdentity;
import dev.openbrain.identity.GitLabProposalAccess;
import dev.openbrain.identity.PatVault;
import dev.openbrain.knowledge.application.DocumentNotFound;
import dev.openbrain.knowledge.application.ReadDocument;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.proposals.ProposalPathRules;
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
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Checks scope, validates the whole request, and only then checks write rights and reads the PAT. Invalid requests fail
 * with {@link ProposalFailure.Code#INVALID_REQUEST} before any credential is touched.
 */
public final class PublishProposal {
    private static final Logger LOG = LoggerFactory.getLogger(PublishProposal.class);
    private static final int MAX_TITLE = 200;
    /** Control characters and Unicode line or paragraph separators: none may appear in a title, which lands in YAML. */
    private static final Pattern TITLE_BREAK = Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}]");

    /** Untrusted input: any field may be missing, so every field is nullable until {@link #publish} has validated it. */
    public record Request(@Nullable String title, @Nullable String content, @Nullable String path,
            @Nullable CommitSha baseCommit, @Nullable String origin) {}
    public record Receipt(long id, String branch, String path, String commit, String url) {
        public Receipt(long id, String branch, String path, String commit) {
            this(id, branch, path, commit, "");
        }
    }

    private final CatalogHolder catalogHolder;
    private final GitLabProposalAccess connection;
    private final PatVault pats;
    private final VaultProposalPublisher publisher;
    private final SecretScanner scanner;
    private final Clock clock;
    private final ReadDocument readDocument;
    private final ProposalRepository proposals;

    public PublishProposal(CatalogHolder catalogHolder, GitLabProposalAccess connection, PatVault pats,
            VaultProposalPublisher publisher, SecretScanner scanner, Clock clock, ReadDocument readDocument,
            ProposalRepository proposals) {
        this.catalogHolder = catalogHolder; this.connection = connection; this.pats = pats;
        this.publisher = publisher; this.scanner = scanner; this.clock = clock;
        this.readDocument = readDocument; this.proposals = proposals;
    }

    public Receipt publish(AccessScope scope, CurrentUser user, @Nullable Request request) {
        Catalog catalog = catalogHolder.require();
        if (!scope.userId().equals(user.id()) || !scope.canRead(catalog.vault().id())) {
            throw new ProposalFailure(ProposalFailure.Code.VAULT_ACCESS_REQUIRED);
        }
        if (request == null) throw new ProposalFailure(ProposalFailure.Code.INVALID_REQUEST);
        String title = request.title();
        String content = request.content();
        CommitSha baseCommit = request.baseCommit();
        if (title == null || content == null || baseCommit == null || title.isBlank() || title.length() > MAX_TITLE
                || TITLE_BREAK.matcher(title).find()) {
            throw new ProposalFailure(ProposalFailure.Code.INVALID_REQUEST);
        }
        if (!scanner.scan(title).isEmpty()) throw new ProposalFailure(ProposalFailure.Code.SECRET_FOUND, 1);
        var hits = scanner.scan(content);
        if (!hits.isEmpty()) throw new ProposalFailure(ProposalFailure.Code.SECRET_FOUND, lineAt(content, hits.getFirst().start()));

        String folder = catalog.vaultSettings().proposalFolder().replaceAll("/+$", "");
        String shortId = UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        String requestedPath = request.path();
        String path = requestedPath == null || requestedPath.isBlank()
                ? folder + "/" + slug(title) + "-" + shortId + ".md" : requestedPath;
        if (!ProposalPathRules.check(path).allowed()) throw new ProposalFailure(ProposalFailure.Code.PATH_FORBIDDEN);
        // Existing notes may be edited anywhere the path rules allow; a new note is created in the proposal folder only.
        boolean isNew = isNew(scope, catalog, path);
        if (isNew && !path.startsWith(folder + "/")) throw new ProposalFailure(ProposalFailure.Code.PATH_FORBIDDEN);

        if (!connection.canPropose(user.id())) throw new ProposalFailure(ProposalFailure.Code.NO_WRITE_RIGHTS);
        GitLabIdentity identity = pats.identityOf(user.id()).orElseThrow(() -> new ProposalFailure(ProposalFailure.Code.NO_WRITE_RIGHTS));
        String newContent = isNew ? frontmatter(title, content) : content;
        // The namespace is the requester's own GitLab username from the vault identity, never a value from the request.
        String owner = identity.username().toLowerCase(Locale.ROOT);
        String branch = "open-brain/" + owner + "/" + slug(title) + "-" + shortId;
        String requestedOrigin = request.origin();
        String origin = requestedOrigin == null ? "" : requestedOrigin;
        VaultProposalPublisher.PublishResult result;
        try {
            result = publisher.publish(new ProposalCommit(pats.patOf(user.id()),
                    new GitIdentity(user.name(), user.email()), owner, branch, path, newContent, baseCommit,
                    title, "Vorschlag aus Open Brain", originTrailer(origin, user.id().value())));
        } catch (IllegalArgumentException refused) {
            // The publisher's own gate refused the request; its message is not returned to the browser.
            throw new ProposalFailure(ProposalFailure.Code.INVALID_REQUEST);
        }
        return switch (result) {
            case VaultProposalPublisher.Published p -> {
                var saved = proposals.save(user.id(), path, p.branch(), baseCommit, p.commit(), origin);
                String url = catalog.gitlab().baseUrl().replaceAll("/+$", "") + "/" + catalog.vault().project() + "/-/tree/" + p.branch();
                yield new Receipt(saved.id(), p.branch(), path, p.commit().value(), url);
            }
            case VaultProposalPublisher.BaseChanged changed -> throw new ProposalFailure(ProposalFailure.Code.BASE_CHANGED);
            case VaultProposalPublisher.BranchExists exists -> throw new ProposalFailure(ProposalFailure.Code.BRANCH_EXISTS);
            case VaultProposalPublisher.PushDenied denied -> {
                // The reason is git's scrubbed message; it is logged for operators and never returned to the browser.
                // A refused push almost always means the GitLab role is below Developer.
                LOG.warn("Vault refused proposal branch {}: {}", denied.branch(), denied.reason());
                throw new ProposalFailure(ProposalFailure.Code.NO_WRITE_RIGHTS);
            }
        };
    }

    private boolean isNew(AccessScope scope, Catalog catalog, String path) {
        try {
            readDocument.read(scope, catalog.vault().id(), path, RefKind.MAIN);
            return false;
        } catch (DocumentNotFound missing) {
            return true;
        }
    }

    /** A new note gets frontmatter; the title is one line and escaped, so it cannot end the YAML value. */
    private String frontmatter(String title, String body) {
        String normalized = body.replace("\r\n", "\n").replace('\r', '\n');
        return "---\ntitle: \"" + title.replace("\\", "\\\\").replace("\"", "\\\"") + "\"\n"
                + "created: " + LocalDate.now(clock) + "\n---\n\n" + normalized;
    }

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
