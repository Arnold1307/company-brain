package dev.openbrain.catalog;

/** Database id of a source. {@link #UNASSIGNED} until the source table has been synchronized. */
public record SourceId(long value) {
    public static final SourceId UNASSIGNED = new SourceId(0);
}
