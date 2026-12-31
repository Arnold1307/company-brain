package dev.openbrain.proposals.application;

import dev.openbrain.catalog.CatalogHolder;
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

    private final CatalogHolder catalogHolder;
    private final PatVault pats;
    private final OpenProposalsReader reader;

    public ListOpenProposals(CatalogHolder catalogHolder, PatVault pats, OpenProposalsReader reader) {
        this.catalogHolder = catalogHolder;
        this.pats = pats;
        this.reader = reader;
    }

    public OpenProposalsReader.OpenProposals list(AccessScope scope, CurrentUser user) {
        if (!scope.userId().equals(user.id()) || !scope.canRead(catalogHolder.require().vault().id())) {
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
