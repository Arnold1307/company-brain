package dev.openbrain.knowledge.domain;

import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;

/** A result from one active, readable snapshot. */
public record SearchHit(
        SourceId source,
        String path,
        String anchor,
        RefKind ref,
        CommitSha commit,
        Freshness freshness,
        String text,
        double score,
        boolean notLive) {}
