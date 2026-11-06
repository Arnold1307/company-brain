package dev.openbrain.knowledge;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import java.util.Optional;
import java.util.List;

/**
 * Writes snapshots of a source. A snapshot is invisible to every reader until {@link #activate}; activation replaces
 * the previous active snapshot of the same source and ref in one transaction. A snapshot marked failed is never
 * activated, so the last good state stays visible.
 */
public interface KnowledgeWriter {

    /** Starts a new, invisible snapshot of the source's ref at the commit. */
    SnapshotId beginSnapshot(SourceId source, RefKind ref, CommitSha commit);

    /**
     * Adds a document to a snapshot that is still being built. A section whose content hash matches an already
     * embedded section keeps that embedding.
     */
    void addDocument(SnapshotId snapshot, DocumentInput document);

    /**
     * Records how many commits the snapshot's branch has after the document's last change (shown as freshness).
     * Unrecorded documents count 0. Only for snapshots still being built.
     */
    void recordCommitsBehind(SnapshotId snapshot, String path, int commitsBehind);

    /** Makes the snapshot the one active state of its source and ref. Only a snapshot still being built. */
    void activate(SnapshotId snapshot);

    /** Marks a snapshot still being built as failed, drops its documents and keeps the reason for the status page. */
    void markFailed(SnapshotId snapshot, String reason);

    /** The commit of the active snapshot of the source and ref; empty when none has been activated yet. */
    Optional<CommitSha> activeCommit(SourceId source, RefKind ref);

    /**
     * Startup recovery: every snapshot still BUILDING belongs to a process that died. Marks them failed with the
     * reason and drops their documents; active snapshots are never touched. Returns the number marked failed.
     */
    int failInterruptedBuilds(String reason);

    List<PendingEmbedding> pendingEmbeddings(int limit);

    void beginEmbeddingReindex(String model, int dimensions);

    void saveEmbedding(long chunkId, float[] vector, String model);

    boolean finishEmbeddingReindex();
}
