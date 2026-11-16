package dev.openbrain.identity;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceRef;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.identity.application.port.PatGateway;
import dev.openbrain.identity.application.port.PatGateway.Failure;
import dev.openbrain.identity.application.port.PatGateway.GitLabCallFailed;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.jspecify.annotations.Nullable;

/**
 * Derives a person's {@link AccessScope} from GitLab with their own PAT. First {@code GET /user} checks the PAT, then
 * every configured source (vault and projects) is checked in parallel on virtual threads with
 * {@code GET /projects/:path/repository/tree?per_page=1}; only an answer 200 makes a source readable.
 *
 * <p>A full check is kept in memory for 5 minutes, per account, PAT and active sources (a new PAT or source change is
 * checked at once). When GitLab cannot be reached, the last full check of that account stays valid until 15 minutes
 * after it was made; after that, or without an earlier check, the scope is empty (fail closed). A PAT that GitLab no
 * longer accepts, a removed or an expired connection throws {@link GitLabConnectionRequired} and drops the kept check;
 * the sign-in is not touched.
 */
public final class AccessScopeResolver {

    static final Duration FRESH_FOR = Duration.ofMinutes(5);
    static final Duration GRACE = Duration.ofMinutes(15);

    /** One full check: for which PAT, sources and timestamp what was readable. */
    private record Check(String patDigest, List<SourceRef> sources, Set<SourceId> readable, Instant checkedAt) {}

    private final CatalogHolder catalogHolder;
    private final PatVault vault;
    private final PatGateway gitlab;
    private final Clock clock;
    private final ConcurrentMap<UserId, Check> checks = new ConcurrentHashMap<>();

    AccessScopeResolver(CatalogHolder catalogHolder, PatVault vault, PatGateway gitlab, Clock clock) {
        this.catalogHolder = catalogHolder;
        this.vault = vault;
        this.gitlab = gitlab;
        this.clock = clock;
    }

    public AccessScope resolve(UserId user) {
        List<SourceRef> sources = currentSources();
        String pat;
        try {
            pat = vault.patOf(user);
        } catch (GitLabConnectionRequired e) {
            checks.remove(user);
            throw e;
        }
        String digest = digest(pat);
        Instant now = clock.instant();
        @Nullable Check last = checks.get(user);
        if (last != null && (!last.patDigest().equals(digest) || !last.sources().equals(sources))) {
            checks.remove(user, last);
            last = null;
        }
        if (last != null && isYounger(last, now, FRESH_FOR)) {
            return new AccessScope(user, last.readable());
        }
        Set<SourceId> readable;
        try {
            readable = readableWith(pat, sources);
        } catch (GitLabCallFailed e) {
            if (e.failure() != Failure.UNAVAILABLE) {
                checks.remove(user);
                throw new GitLabConnectionRequired();
            }
            if (last != null && isYounger(last, now, GRACE)) {
                return new AccessScope(user, last.readable());
            }
            if (last != null) {
                checks.remove(user, last);
            }
            return new AccessScope(user, Set.of());
        }
        checks.put(user, new Check(digest, sources, Set.copyOf(readable), now));
        return new AccessScope(user, readable);
    }

    /**
     * Trusted internal drift analysis may read exactly one configured project and the configured vault paired with
     * it. This is deliberately not an all-catalog scope and must never be used for a request or user-facing read.
     */
    public AccessScope forBackgroundDrift(SourceId projectId, SourceId vaultId) {
        List<SourceRef> sources = currentSources();
        SourceRef project = sources.stream().filter(ref -> ref.id().equals(projectId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Project is not configured"));
        SourceRef vault = sources.stream().filter(ref -> ref.id().equals(vaultId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Vault is not configured"));
        if (project.kind() != SourceKind.PROJECT || vault.kind() != SourceKind.VAULT || projectId.equals(vaultId)) {
            throw new IllegalArgumentException("Background drift scope must contain one configured project and vault");
        }
        return new AccessScope(new UserId(0), Set.of(projectId, vaultId));
    }

    /**
     * Trusted internal vault reading (e.g. note owner resolution) may read the configured vault.
     */
    public AccessScope forVault(SourceId vaultId) {
        List<SourceRef> sources = currentSources();
        SourceRef vault = sources.stream().filter(ref -> ref.id().equals(vaultId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Vault is not configured"));
        if (vault.kind() != SourceKind.VAULT) {
            throw new IllegalArgumentException("Source is not a vault");
        }
        return new AccessScope(new UserId(0), Set.of(vaultId));
    }

    private List<SourceRef> currentSources() {
        Catalog catalog = catalogHolder.require();
        List<SourceRef> refs = new ArrayList<>();
        refs.add(catalog.vault());
        catalog.projects().forEach(p -> refs.add(p.ref()));
        return List.copyOf(refs);
    }

    /**
     * Checks the PAT, then every source. Throws {@link GitLabCallFailed}: a refused token wins over an unreachable
     * GitLab, so a revoked PAT is reported as such even when some calls also failed.
     */
    private Set<SourceId> readableWith(String pat, List<SourceRef> sources) {
        gitlab.account(pat);
        Map<SourceId, Future<Boolean>> answers = new LinkedHashMap<>();
        try (ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor()) {
            for (SourceRef source : sources) {
                answers.put(source.id(), threads.submit(() -> gitlab.canReadRepository(pat, source.project())));
            }
        }
        Set<SourceId> readable = new HashSet<>();
        @Nullable Failure worst = null;
        for (Map.Entry<SourceId, Future<Boolean>> answer : answers.entrySet()) {
            try {
                if (answer.getValue().get()) {
                    readable.add(answer.getKey());
                }
            } catch (ExecutionException e) {
                Failure failure = e.getCause() instanceof GitLabCallFailed f ? f.failure() : Failure.UNAVAILABLE;
                worst = worst == null || worst == Failure.UNAVAILABLE ? failure : worst;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                worst = worst == null ? Failure.UNAVAILABLE : worst;
            }
        }
        if (worst != null) {
            throw new GitLabCallFailed(worst);
        }
        return readable;
    }

    private static boolean isYounger(Check check, Instant now, Duration limit) {
        return Duration.between(check.checkedAt(), now).compareTo(limit) < 0;
    }

    private static String digest(String pat) {
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(pat.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
