package dev.openbrain.knowledge;

/** Active chunk text waiting for an embedding. */
public record PendingEmbedding(long id, String text) {}
