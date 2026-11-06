package dev.openbrain.platform;

import java.util.List;

/**
 * Implemented by modules that have something to say on the status page (embedding backlog, drift checks, ...). The
 * status page collects all beans of this type, so the producing module does not know its consumers and the
 * {@code ingestion} module does not know its contributors. Contributions name no content of any source.
 */
public interface StatusContributor {

    List<StatusNote> notes();
}
