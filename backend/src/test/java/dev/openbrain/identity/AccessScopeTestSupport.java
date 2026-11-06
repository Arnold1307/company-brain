package dev.openbrain.identity;

import dev.openbrain.catalog.SourceId;
import java.util.Set;

/**
 * For tests of other modules: an {@link AccessScope} with exactly the given readable sources, without asking GitLab.
 * Lives in the test tree only; production code can get a scope from {@link AccessScopeResolver} alone.
 */
public final class AccessScopeTestSupport {

    /** The account the scopes of {@link #scopeOf} belong to. */
    public static final UserId TEST_USER = new UserId(1);

    private AccessScopeTestSupport() {}

    public static AccessScope scopeOf(SourceId... readable) {
        return new AccessScope(TEST_USER, Set.of(readable));
    }

    public static AccessScope scopeOfAs(UserId user, SourceId... readable) {
        return new AccessScope(user, Set.of(readable));
    }
}
