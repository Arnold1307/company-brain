package dev.openbrain.drift.application;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

public record FindingPage(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<FindingView> items) {
    public FindingPage {
        items = List.copyOf(items);
    }
}
