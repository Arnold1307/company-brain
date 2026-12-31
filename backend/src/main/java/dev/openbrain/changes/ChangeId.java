package dev.openbrain.changes;

import com.fasterxml.jackson.annotation.JsonValue;

/** Serialised as a plain number on the wire. */
public record ChangeId(@JsonValue long value) {}
