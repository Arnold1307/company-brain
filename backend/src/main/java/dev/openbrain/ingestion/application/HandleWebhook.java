package dev.openbrain.ingestion.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.platform.jobs.JobQueue;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Takes a GitLab push event and queues the sync it asks for; the work itself runs in the job. The secret is compared
 * in constant time, and a blank configured secret refuses everything. The event is only a hint which source and ref
 * moved: the commit in it is used for the job key and nothing else, the job fetches the branch itself.
 */
public final class HandleWebhook {

    public enum Result {
        ACCEPTED,
        UNAUTHORIZED,
        BAD_PAYLOAD
    }

    static final int PRIORITY = 10;
    private static final String REF_PREFIX = "refs/heads/";

    private final CatalogHolder catalogHolder;
    private final JobQueue queue;
    private final JsonMapper json;
    private final Clock clock;

    public HandleWebhook(CatalogHolder catalogHolder, JobQueue queue, JsonMapper json, Clock clock) {
        this.catalogHolder = catalogHolder;
        this.queue = queue;
        this.json = json;
        this.clock = clock;
    }

    /** @param token the value of the {@code X-Gitlab-Token} header, if there was one */
    public Result handle(@Nullable String token, String body) {
        Catalog catalog = catalogHolder.current().orElse(null);
        if (catalog == null || !authentic(catalog, token)) {
            return Result.UNAUTHORIZED;
        }
        JsonNode event;
        try {
            event = json.readTree(body);
        } catch (RuntimeException broken) {
            return Result.BAD_PAYLOAD;
        }
        if (event == null || !event.isObject()) {
            return Result.BAD_PAYLOAD;
        }
        if (!"push".equals(event.path("object_kind").asString(""))) {
            return Result.ACCEPTED;
        }
        String ref = event.path("ref").asString("");
        String project = event.path("project").path("path_with_namespace").asString("");
        if (!ref.startsWith(REF_PREFIX) || project.isEmpty()) {
            return Result.ACCEPTED;
        }
        String commit = event.path("checkout_sha").asString(event.path("after").asString(""));
        for (Target target : targets(catalog, project, ref.substring(REF_PREFIX.length()))) {
            queue.enqueue(
                    SyncJob.TYPE,
                    target.source().value() + ":" + target.ref() + ":" + keyPart(commit),
                    new SyncJob(target.source().value(), target.ref()),
                    clock.instant(),
                    PRIORITY);
        }
        return Result.ACCEPTED;
    }

    private record Target(SourceId source, RefKind ref) {}

    private List<Target> targets(Catalog catalog, String gitlabPath, String branch) {
        List<Target> targets = new ArrayList<>();
        if (catalog.vault().project().equals(gitlabPath)) {
            if (catalog.vaultSettings().mainBranch().equals(branch)) {
                targets.add(new Target(catalog.vault().id(), RefKind.MAIN));
            }
            return targets;
        }
        for (ProjectSource p : catalog.projects()) {
            if (p.ref().project().equals(gitlabPath)) {
                if (p.developBranch().equals(branch)) {
                    targets.add(new Target(p.ref().id(), RefKind.DEVELOP));
                }
                if (p.liveBranch().equals(branch)) {
                    targets.add(new Target(p.ref().id(), RefKind.LIVE));
                }
            }
        }
        return targets;
    }

    /**
     * The commit of the event, when it looks like a real one; otherwise a random part, so an unusable event never
     * blocks a later one by sharing its key.
     */
    private static String keyPart(String commit) {
        try {
            if (!new CommitSha(commit).value().chars().allMatch(c -> c == '0')) {
                return commit;
            }
        } catch (IllegalArgumentException notACommit) {
            // falls through to the random part
        }
        return "hook-" + UUID.randomUUID();
    }

    private boolean authentic(Catalog catalog, @Nullable String token) {
        String secret = catalog.gitlab().webhookSecret();
        if (secret == null || secret.isBlank() || token == null || token.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(sha256(secret), sha256(token));
    }

    /** Hashing both sides first makes the compared arrays equally long, so the length of the secret is not leaked. */
    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
