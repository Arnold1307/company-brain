package dev.openbrain.proposals.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.GitLabIdentity;
import dev.openbrain.identity.GitLabProposalAccess;
import dev.openbrain.identity.PatVault;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.proposals.GitIdentity;
import dev.openbrain.proposals.ProposalCommit;
import dev.openbrain.proposals.ProposalPathRules;
import dev.openbrain.proposals.application.port.ProposalRepository;
import dev.openbrain.proposals.application.port.VaultProposalPublisher;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Publishes a multi-file Vault proposal (such as generated documentation) in one commit and merge request while keeping
 * secret scanning, path checks, and PAT handling inside the proposals boundary.
 */
public final class PublishBatchProposal {
    private static final Logger LOG = LoggerFactory.getLogger(PublishBatchProposal.class);
    private static final int MAX_TITLE = 200;
    private static final Pattern TITLE_BREAK = Pattern.compile("[\\p{Cc}\\p{Zl}\\p{Zp}]");

    public record BatchRequest(
            @Nullable String title,
            @Nullable String description,
            @Nullable String branchSlug,
            @Nullable List<ProposalCommit.FileChange> files,
            @Nullable CommitSha baseCommit,
            @Nullable String origin) {}

    public record BatchReceipt(long id, String branch, String commit, String url) {}

    private final CatalogHolder catalogHolder;
    private final GitLabProposalAccess connection;
    private final PatVault pats;
    private final VaultProposalPublisher publisher;
    private final SecretScanner scanner;
    private final ProposalRepository proposals;

    public PublishBatchProposal(
            CatalogHolder catalogHolder,
            GitLabProposalAccess connection,
            PatVault pats,
            VaultProposalPublisher publisher,
            SecretScanner scanner,
            ProposalRepository proposals) {
        this.catalogHolder = catalogHolder;
        this.connection = connection;
        this.pats = pats;
        this.publisher = publisher;
        this.scanner = scanner;
        this.proposals = proposals;
    }

    public BatchReceipt publish(AccessScope scope, CurrentUser user, @Nullable BatchRequest request) {
        Catalog catalog = catalogHolder.require();
        if (!scope.userId().equals(user.id()) || !scope.canRead(catalog.vault().id())) {
            throw new ProposalFailure(ProposalFailure.Code.VAULT_ACCESS_REQUIRED);
        }
        if (request == null) {
            throw new ProposalFailure(ProposalFailure.Code.INVALID_REQUEST);
        }
        String title = request.title();
        CommitSha baseCommit = request.baseCommit();
        List<ProposalCommit.FileChange> files = request.files();
        if (title == null
                || baseCommit == null
                || files == null
                || files.isEmpty()
                || title.isBlank()
                || title.length() > MAX_TITLE
                || TITLE_BREAK.matcher(title).find()) {
            throw new ProposalFailure(ProposalFailure.Code.INVALID_REQUEST);
        }
        String description = request.description() == null ? "Doku aus Open Brain" : request.description();
        if (!scanner.scan(title).isEmpty() || !scanner.scan(description).isEmpty()) {
            throw new ProposalFailure(ProposalFailure.Code.SECRET_FOUND, 1);
        }
        for (ProposalCommit.FileChange file : files) {
            if (file == null || file.path() == null || file.newContent() == null) {
                throw new ProposalFailure(ProposalFailure.Code.INVALID_REQUEST);
            }
            if (!ProposalPathRules.check(file.path()).allowed()) {
                throw new ProposalFailure(ProposalFailure.Code.PATH_FORBIDDEN);
            }
            var hits = scanner.scan(file.newContent());
            if (!hits.isEmpty()) {
                throw new ProposalFailure(ProposalFailure.Code.SECRET_FOUND, lineAt(file.newContent(), hits.getFirst().start()));
            }
        }
        if (!connection.canPropose(user.id())) {
            throw new ProposalFailure(ProposalFailure.Code.NO_WRITE_RIGHTS);
        }
        GitLabIdentity identity = pats.identityOf(user.id())
                .orElseThrow(() -> new ProposalFailure(ProposalFailure.Code.NO_WRITE_RIGHTS));
        String owner = identity.username().toLowerCase(Locale.ROOT);
        String slug = slug(request.branchSlug());
        String branch = "open-brain/" + owner + "/" + slug;
        String origin = originTrailer(request.origin(), user.id().value());
        VaultProposalPublisher.PublishResult result;
        try {
            result = publisher.publish(new ProposalCommit(
                    pats.patOf(user.id()),
                    new GitIdentity(user.name(), user.email()),
                    owner,
                    branch,
                    files,
                    true,
                    baseCommit,
                    title,
                    description,
                    origin));
        } catch (IllegalArgumentException refused) {
            throw new ProposalFailure(ProposalFailure.Code.INVALID_REQUEST);
        }
        return switch (result) {
            case VaultProposalPublisher.Published p -> {
                var saved = proposals.save(
                        user.id(), files.getFirst().path(), p.branch(), baseCommit, p.commit(), origin);
                String url = catalog.gitlab().baseUrl().replaceAll("/+$", "")
                        + "/"
                        + catalog.vault().project()
                        + "/-/tree/"
                        + p.branch();
                yield new BatchReceipt(saved.id(), p.branch(), p.commit().value(), url);
            }
            case VaultProposalPublisher.BaseChanged changed -> throw new ProposalFailure(ProposalFailure.Code.BASE_CHANGED);
            case VaultProposalPublisher.BranchExists exists -> throw new ProposalFailure(ProposalFailure.Code.BRANCH_EXISTS);
            case VaultProposalPublisher.PushDenied denied -> {
                LOG.warn("Vault refused batch proposal branch {}: {}", denied.branch(), denied.reason());
                throw new ProposalFailure(ProposalFailure.Code.NO_WRITE_RIGHTS);
            }
        };
    }

    private static String originTrailer(@Nullable String origin, long userId) {
        if (origin == null || !origin.matches("[a-z][a-z0-9-]{0,30}/[A-Za-z0-9._-]{1,100}")) {
            return "open-brain/" + userId;
        }
        return origin;
    }

    private static String slug(@Nullable String raw) {
        String value = raw == null
                ? ""
                : Normalizer.normalize(raw, Normalizer.Form.NFKD)
                        .replaceAll("\\p{M}+", "")
                        .toLowerCase(Locale.ROOT)
                        .replaceAll("[^a-z0-9._-]+", "-")
                        .replaceAll("^[^a-z0-9]+|[^a-z0-9]+$", "");
        if (value.isBlank()) {
            value = "doku";
        }
        return value.substring(0, Math.min(79, value.length()));
    }

    private static int lineAt(String text, int offset) {
        return 1 + (int) text.substring(0, Math.min(offset, text.length())).chars().filter(c -> c == '\n').count();
    }
}
