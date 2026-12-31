package dev.openbrain.drift.domain;

import io.swagger.v3.oas.annotations.media.Schema;

public record FindingId(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long value) {}
