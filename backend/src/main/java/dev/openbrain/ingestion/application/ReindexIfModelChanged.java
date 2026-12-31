package dev.openbrain.ingestion.application;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.knowledge.KnowledgeWriter;

/** Starts a shadow embedding build when configured model or dimensions change. */
public final class ReindexIfModelChanged {
    private final KnowledgeWriter writer;
    public ReindexIfModelChanged(KnowledgeWriter writer) { this.writer = writer; }
    public void run(AiSettings settings) { writer.beginEmbeddingReindex(settings.embeddingModel(), settings.embeddingDimensions()); }
}
