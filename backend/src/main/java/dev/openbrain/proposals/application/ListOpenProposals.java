package dev.openbrain.proposals.application;

import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.PatVault;
import dev.openbrain.proposals.application.port.OpenProposalsReader;
import java.util.List;
import org.springframework.stereotype.Service;

/** Lists GitLab merge requests in the configured vault for a user who can read that vault. */
@Service
public final class ListOpenProposals {
    public static final class NotReadable extends RuntimeException { private static final long serialVersionUID = 1L; }
    public static final class Unavailable extends RuntimeException { private static final long serialVersionUID = 1L; }

    private final PatVault pats;
    private final OpenProposalsReader reader;

    public ListOpenProposals(PatVault pats, OpenProposalsReader reader) {
        this.pats = pats;
        this.reader = reader;
    }

    public List<OpenProposalsReader.Proposal> list(CurrentUser user) {
        try {
            return reader.list(pats.patOf(user.id()));
        } catch (OpenProposalsReader.NotReadable denied) {
            throw new NotReadable();
        } catch (RuntimeException unavailable) {
            throw new Unavailable();
        }
    }
}
