package dev.openbrain.catalog;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * Database id of a source, serialised as a plain number on the wire. {@link #UNASSIGNED} until the source table
 * has been synchronized.
 */
public record SourceId(@JsonValue long value) {
    public static final SourceId UNASSIGNED = new SourceId(0);
}
