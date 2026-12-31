package dev.openbrain.identity;

import dev.openbrain.catalog.SourceId;
import java.util.Set;

/**
 * Read scope for a company service that has already presented {@code COMPANY_BRAIN_SERVICE_TOKEN}.
 * This is not a person and is not derived from a GitLab PAT.
 */
public final class ServiceReadScope {

    /** Sentinel account. No row in {@code app_user} uses this id. */
    public static final UserId SERVICE = new UserId(0);

    private ServiceReadScope() {}

    public static AccessScope of(Set<SourceId> sources) {
        return new AccessScope(SERVICE, sources);
    }
}
