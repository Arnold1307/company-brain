package dev.openbrain.ingestion.domain;

import java.util.List;

/** A wikilink with its resolution state and all candidate target paths (empty when dead or same-note). */
public record ResolvedLink(RawLink link, LinkState state, List<String> targetPaths) {}
