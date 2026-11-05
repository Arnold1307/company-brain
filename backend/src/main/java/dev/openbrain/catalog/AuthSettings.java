package dev.openbrain.catalog;

/** Sign-in settings from {@code auth} in the central configuration. {@code localEnabled=false} switches passwords off. */
public record AuthSettings(boolean localEnabled) {}
