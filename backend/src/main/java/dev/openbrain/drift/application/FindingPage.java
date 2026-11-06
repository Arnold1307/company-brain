package dev.openbrain.drift.application;

import java.util.List;

public record FindingPage(List<FindingView> items) {
    public FindingPage {
        items = List.copyOf(items);
    }
}
