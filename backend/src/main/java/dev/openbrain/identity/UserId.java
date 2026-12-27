package dev.openbrain.identity;

import io.swagger.v3.oas.annotations.media.Schema;

/** Identifies an account. */
public record UserId(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) long value) {}
