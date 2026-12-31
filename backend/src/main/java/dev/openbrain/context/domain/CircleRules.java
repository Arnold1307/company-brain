package dev.openbrain.context.domain;

import java.util.Locale;
import org.jspecify.annotations.Nullable;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure validation rules for Kontext-Zirkel and their Elemente. A circle never stores credentials: any item payload
 * that names an auth token or a secret is refused, so a token can only live in the encrypted MCP token store.
 */
public final class CircleRules {
    public static final int MAX_NAME = 255;
    public static final int MAX_DESCRIPTION = 2000;
    public static final int MAX_ITEMS = 50;
    public static final int MAX_PAYLOAD_CHARS = 20_000;
    public static final Set<String> ITEM_TYPES = Set.of("skill", "hook", "mcp", "prompt", "data", "rag");

    private static final Pattern SECRET_KEY = Pattern.compile(
            "\"[\t ]*(authToken|auth_token|token|password|secret|apiKey|api_key)[\t ]*\"[\t ]*:",
            Pattern.CASE_INSENSITIVE);

    private CircleRules() {}

    public static String requireName(String name) {
        return requireText(name, "Name", MAX_NAME);
    }

    public static @Nullable String optionalDescription(@Nullable String description) {
        if (description == null || description.isBlank()) return null;
        if (description.length() > MAX_DESCRIPTION) throw new InvalidCircle("Beschreibung ist zu lang.");
        return description.strip();
    }

    public static void checkItems(int count) {
        if (count > MAX_ITEMS) throw new InvalidCircle("Ein Zirkel enthält höchstens " + MAX_ITEMS + " Elemente.");
    }

    public static String itemType(String type) {
        String normalized = type == null ? "" : type.strip().toLowerCase(Locale.ROOT);
        if (!ITEM_TYPES.contains(normalized)) throw new InvalidCircle("Unbekannter Elementtyp.");
        return normalized;
    }

    public static String payload(@Nullable String payload) {
        if (payload == null || payload.isBlank()) return "{}";
        if (payload.length() > MAX_PAYLOAD_CHARS) throw new InvalidCircle("Element ist zu groß.");
        if (SECRET_KEY.matcher(payload).find()) {
            throw new InvalidCircle("Zugangsdaten gehören nicht in einen Zirkel. Bitte den persönlichen MCP-Token verwenden.");
        }
        return payload;
    }

    private static String requireText(String value, String field, int max) {
        if (value == null || value.isBlank()) throw new InvalidCircle(field + " ist erforderlich.");
        String stripped = value.strip();
        if (stripped.length() > max) throw new InvalidCircle(field + " ist zu lang.");
        return stripped;
    }

    /** Validation failure with a message that is safe to show to the user. */
    public static final class InvalidCircle extends RuntimeException {
        public InvalidCircle(String message) { super(message); }
    }
}
