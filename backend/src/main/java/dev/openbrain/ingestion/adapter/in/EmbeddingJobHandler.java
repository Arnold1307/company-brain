package dev.openbrain.ingestion.adapter.in;

import dev.openbrain.ingestion.application.EmbedPendingChunks;
import dev.openbrain.ingestion.application.EmbeddingJob;
import dev.openbrain.platform.jobs.JobHandler;
import org.springframework.stereotype.Component;

@Component
public final class EmbeddingJobHandler implements JobHandler<EmbeddingJob> {
    private final EmbedPendingChunks embed;
    public EmbeddingJobHandler(EmbedPendingChunks embed) { this.embed = embed; }
    @Override public String type() { return "embed"; }
    @Override public Class<EmbeddingJob> payloadType() { return EmbeddingJob.class; }
    @Override public void handle(EmbeddingJob payload) { embed.run(); }
}
