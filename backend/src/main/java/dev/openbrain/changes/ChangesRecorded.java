package dev.openbrain.changes;

import dev.openbrain.catalog.SourceId;
import java.util.List;

public record ChangesRecorded(SourceId source, List<ChangeId> changes, boolean baseline) {
    public ChangesRecorded {
        changes = List.copyOf(changes);
    }
}
