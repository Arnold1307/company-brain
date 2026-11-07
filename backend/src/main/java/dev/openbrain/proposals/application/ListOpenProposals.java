package dev.openbrain.proposals.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.PatVault;
import dev.openbrain.proposals.application.port.OpenProposalsReader;
import org.springframework.stereotype.Service;

/**
 * Lists the open merge requests and proposal branches of the configured vault. A user without access to the vault, or
 * whose GitLab credential cannot read the vault, gets an empty listing rather than an error.
 */
@Service
public final class ListOpenProposals {
    public static final class Unavailable extends RuntimeException { private static final long serialVersionUID = 1L; }

    private final Catalog catalog;
    private final PatVault pats;
    private final OpenProposalsReader reader;

    public ListOpenProposals(Catalog catalog, PatVault pats, OpenProposalsReader reader) {
        this.catalog = catalog;
        this.pats = pats;
        this.reader = reader;
    }

    public OpenProposalsReader.OpenProposals list(AccessScope scope, CurrentUser user) {
        if (!scope.userId().equals(user.id()) || !scope.canRead(catalog.vault().id())) {
            return OpenProposalsReader.OpenProposals.EMPTY;
        }
        try {
            return reader.list(pats.patOf(user.id()));
        } catch (OpenProposalsReader.NotReadable denied) {
            return OpenProposalsReader.OpenProposals.EMPTY;
        } catch (RuntimeException unavailable) {
            throw new Unavailable();
        }
    }
}
