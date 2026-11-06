package dev.openbrain.changes.application;

import java.util.List;

public record ChangePage(List<ChangeView> items) {
    public ChangePage {
        items = List.copyOf(items);
    }
}
