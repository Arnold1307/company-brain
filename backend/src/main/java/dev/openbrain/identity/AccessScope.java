package dev.openbrain.identity;

import dev.openbrain.catalog.SourceId;
import java.util.Collection;
import java.util.Set;

/**
 * Proof of what one person may read: the sources whose repository content their PAT can read in GitLab. Only
 * {@link AccessScopeResolver} creates it (the constructor is package-private), and every read operation on content
 * takes it as a parameter. Immutable.
 */
public final class AccessScope {

    private final UserId userId;
    private final Set<SourceId> readable;

    AccessScope(UserId userId, Set<SourceId> readable) {
        this.userId = userId;
        this.readable = Set.copyOf(readable);
    }

    public UserId userId() {
        return userId;
    }

    public boolean canRead(SourceId source) {
        return readable.contains(source);
    }

    /**
     * True when the collection names at least one source and every one of them is readable. An empty collection is
     * false (fail closed): a broken or empty source list must not open content.
     */
    public boolean canReadAll(Collection<SourceId> sources) {
        return !sources.isEmpty() && readable.containsAll(sources);
    }

    /** The readable sources, unmodifiable. */
    public Set<SourceId> readable() {
        return readable;
    }

    @Override
    public String toString() {
        return "AccessScope[userId=" + userId.value() + ", readable=" + readable.size() + "]";
    }
}
