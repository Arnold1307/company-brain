package dev.openbrain.ingestion.application;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;

public record EmbeddingJob(SourceId source, RefKind ref, CommitSha commit) {}
