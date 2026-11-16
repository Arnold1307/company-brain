package dev.openbrain.context.application;

import dev.openbrain.identity.UserId;
import java.time.Instant;
import java.util.List;

public record CircleView(long id, UserId owner, String name, String description, String visibility,
        List<ItemView> items, Instant updatedAt) {
    public CircleView { items = List.copyOf(items); }

    public record ItemView(long id, String type, String name, boolean active, boolean requiresAuth, String payload) {}
}
