package dev.openbrain.ingestion.application;

import dev.openbrain.catalog.AiSettings;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.platform.StatusContributor;
import dev.openbrain.platform.StatusNote;
import dev.openbrain.platform.ai.AiUnavailableException;
import dev.openbrain.platform.ai.EmbeddingGateway;
import dev.openbrain.platform.jobs.RetryLater;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Batches active chunks for embedding; plain-text chunks remain available if the provider is down. */
public final class EmbedPendingChunks implements StatusContributor {
    private static final int BATCH_SIZE = 32;
    private final CatalogHolder catalogHolder;
    private final KnowledgeWriter writer;
    private final EmbeddingGateway gateway;
    private final SecretScanner secrets;
    private final Clock clock;
    private final ReindexIfModelChanged reindex;
    private volatile boolean unavailable;
    private volatile boolean secretMasked;

    public EmbedPendingChunks(CatalogHolder catalogHolder, KnowledgeWriter writer, EmbeddingGateway gateway,
            SecretScanner secrets, Clock clock) {
        this.catalogHolder = catalogHolder;
        this.writer = writer;
        this.gateway = gateway;
        this.secrets = secrets;
        this.clock = clock;
        this.reindex = new ReindexIfModelChanged(writer);
    }

    public void run() {
        catalogHolder.current().ifPresent(c -> run(c.ai()));
    }

    /** Embeds pending chunks with the given settings; a changed model or dimension starts a shadow rebuild. */
    public void run(AiSettings settings) {
        try {
            reindex.run(settings);
            List<dev.openbrain.knowledge.PendingEmbedding> chunks = writer.pendingEmbeddings(BATCH_SIZE);
            while (!chunks.isEmpty()) {
                List<String> texts = new ArrayList<>(chunks.size());
                for (var chunk : chunks) {
                    // the warning comes from the check on the raw section text at sync time, because the stored
                    // text is already masked; masking again here guarantees nothing secret reaches the provider
                    if (chunk.secretMasked()) secretMasked = true;
                    texts.add(secrets.mask(chunk.text()));
                }
                List<float[]> vectors = gateway.embed(texts);
                if (vectors.size() != chunks.size()) throw new AiUnavailableException();
                for (int i = 0; i < chunks.size(); i++) {
                    float[] vector = vectors.get(i);
                    if (vector.length != settings.embeddingDimensions()) throw new AiUnavailableException();
                    writer.saveEmbedding(chunks.get(i).id(), vector, settings.embeddingModel());
                }
                chunks = writer.pendingEmbeddings(BATCH_SIZE);
            }
            if (!writer.finishEmbeddingReindex()) throw new RetryLater(clock.instant().plus(Duration.ofMinutes(1)));
            unavailable = false;
        } catch (RetryLater retry) {
            throw retry;
        } catch (RuntimeException e) {
            unavailable = true;
            throw new RetryLater(clock.instant().plus(Duration.ofMinutes(1)));
        }
    }

    @Override public List<StatusNote> notes() {
        List<StatusNote> notes = new ArrayList<>();
        if (unavailable) notes.add(new StatusNote(null, "KI", "KI nicht erreichbar; Volltextsuche bleibt verfügbar"));
        if (secretMasked) notes.add(new StatusNote(null, "KI", "Secret vor dem Embedding maskiert"));
        return List.copyOf(notes);
    }
}
