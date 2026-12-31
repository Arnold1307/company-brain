package dev.openbrain.platform;

/** A secret-like span found in text: {@code type} names the pattern, [start, end) the position. */
public record SecretHit(String type, int start, int end) {}
