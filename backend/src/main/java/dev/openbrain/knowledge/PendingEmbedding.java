package dev.openbrain.knowledge;

/** Active chunk text waiting for an embedding; {@code secretMasked} tells whether masking changed the text. */
public record PendingEmbedding(long id, String text, boolean secretMasked) {}
