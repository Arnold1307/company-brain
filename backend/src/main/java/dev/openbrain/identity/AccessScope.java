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

    /** True when every given source is readable; an empty collection names no source and is therefore readable. */
    public boolean canReadAll(Collection<SourceId> sources) {
        return readable.containsAll(sources);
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
