package dev.openbrain.drift.domain;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(oneOf = {Quote.class, SearchedArea.class})
public sealed interface Evidence permits Quote, SearchedArea {}
