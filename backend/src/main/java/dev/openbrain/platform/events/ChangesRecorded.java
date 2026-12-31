package dev.openbrain.platform.events;

import dev.openbrain.catalog.SourceId;
import java.util.List;

/** Shared event contract; deliberately contains primitives and platform catalog value types only. */
public record ChangesRecorded(SourceId source, List<RecordedChange> changes, boolean baseline) {
    public ChangesRecorded { changes = List.copyOf(changes); }
}
