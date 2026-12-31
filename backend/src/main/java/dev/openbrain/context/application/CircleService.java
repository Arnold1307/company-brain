package dev.openbrain.context.application;

import org.springframework.stereotype.Service;
import dev.openbrain.context.application.port.CircleRepository;
import dev.openbrain.context.domain.CircleRules;
import dev.openbrain.identity.UserId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Kontext-Zirkel of one Konto: create, read, replace, delete. Writes are owner-only. */
@Service
public class CircleService {
    private final CircleRepository circles;

    public CircleService(CircleRepository circles) { this.circles = circles; }

    public record ItemInput(String type, String name, boolean active, boolean requiresAuth, @Nullable String payload) {}

    public long create(UserId owner, String name, @Nullable String description, @Nullable String visibility,
            List<ItemInput> items) {
        List<CircleView.ItemView> checked = checkItems(items);
        return circles.insert(owner, CircleRules.requireName(name), CircleRules.optionalDescription(description),
                visibility(visibility), checked);
    }

    public boolean replace(long id, UserId owner, String name, @Nullable String description, @Nullable String visibility,
            List<ItemInput> items) {
        List<CircleView.ItemView> checked = checkItems(items);
        return circles.replace(id, owner, CircleRules.requireName(name), CircleRules.optionalDescription(description),
                visibility(visibility), checked);
    }

    public boolean delete(long id, UserId owner) { return circles.delete(id, owner); }

    public Optional<CircleView> get(long id, UserId viewer) { return circles.find(id, viewer); }

    public List<CircleView> listOwn(UserId owner) { return circles.listOwn(owner); }

    private static List<CircleView.ItemView> checkItems(List<ItemInput> items) {
        List<ItemInput> input = items == null ? List.of() : items;
        CircleRules.checkItems(input.size());
        List<CircleView.ItemView> result = new ArrayList<>();
        for (ItemInput item : input) {
            result.add(new CircleView.ItemView(0, CircleRules.itemType(item.type()),
                    CircleRules.requireName(item.name()), item.active(), item.requiresAuth(),
                    CircleRules.payload(item.payload())));
        }
        return result;
    }

    private static String visibility(@Nullable String raw) {
        String value = raw == null || raw.isBlank() ? "private" : raw.strip().toLowerCase(Locale.ROOT);
        if (!value.equals("private") && !value.equals("shared")) {
            throw new CircleRules.InvalidCircle("Sichtbarkeit muss privat oder geteilt sein.");
        }
        return value;
    }
}
