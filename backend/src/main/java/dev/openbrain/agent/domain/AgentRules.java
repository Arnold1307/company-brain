package dev.openbrain.agent.domain;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jspecify.annotations.Nullable;

/**
 * Pure validation rules for agents. A run is bounded: at most {@link #MAX_STEPS} steps, each with a fixed prompt and
 * the sources it may ask (the owner's readable sources are checked again at run time).
 */
public final class AgentRules {
    public static final int MAX_NAME = 255;
    public static final int MAX_DESCRIPTION = 2000;
    public static final int MAX_STEPS = 10;
    public static final int MAX_PROMPT = 4000;
    public static final int MAX_SOURCES_PER_STEP = 50;
    public static final int MAX_RUNTIME_MIN = 1440;
    public static final int DEFAULT_RUNTIME_MIN = 30;
    /** Webhook triggers need a secret per agent and are added with the webhook endpoint, so they are refused for now. */
    public static final Set<String> TRIGGERS = Set.of("MANUAL", "CRON");
    public static final Set<String> STEP_TYPES = Set.of("ASK");
    public static final Set<String> MODES = Set.of("FRAGE", "FEHLER", "IDEEN");

    private AgentRules() {}

    public static String requireName(@Nullable String name) {
        return requireText(name, "Name", MAX_NAME);
    }

    public static @Nullable String optionalDescription(@Nullable String description) {
        if (description == null || description.isBlank()) return null;
        if (description.length() > MAX_DESCRIPTION) throw new InvalidAgent("Beschreibung ist zu lang.");
        return description.strip();
    }

    public static String trigger(@Nullable String raw) {
        String value = raw == null || raw.isBlank() ? "MANUAL" : raw.strip().toUpperCase(Locale.ROOT);
        if (value.equals("WEBHOOK")) throw new InvalidAgent("Webhook-Auslöser sind noch nicht verfügbar.");
        if (!TRIGGERS.contains(value)) throw new InvalidAgent("Unbekannter Auslöser.");
        return value;
    }

    /** The cron expression is required for CRON agents and ignored otherwise; its syntax is checked by the service. */
    public static @Nullable String cron(String trigger, @Nullable String expression) {
        if (!trigger.equals("CRON")) return null;
        if (expression == null || expression.isBlank()) throw new InvalidAgent("Ein Zeitplan braucht einen Cron-Ausdruck.");
        return expression.strip();
    }

    public static List<AgentStep> steps(@Nullable List<AgentStep> raw) {
        List<AgentStep> input = raw == null ? List.of() : raw;
        if (input.isEmpty()) throw new InvalidAgent("Ein Agent braucht mindestens einen Schritt.");
        if (input.size() > MAX_STEPS) throw new InvalidAgent("Ein Agent hat höchstens " + MAX_STEPS + " Schritte.");
        return input.stream().map(AgentRules::step).toList();
    }

    public static int runtimeMinutes(@Nullable Integer minutes) {
        int value = minutes == null ? DEFAULT_RUNTIME_MIN : minutes;
        if (value < 1 || value > MAX_RUNTIME_MIN) {
            throw new InvalidAgent("Die Laufzeit muss zwischen 1 und " + MAX_RUNTIME_MIN + " Minuten liegen.");
        }
        return value;
    }

    private static AgentStep step(AgentStep step) {
        String type = step.type() == null ? "" : step.type().strip().toUpperCase(Locale.ROOT);
        if (!STEP_TYPES.contains(type)) throw new InvalidAgent("Unbekannter Schritt.");
        String mode = step.mode() == null || step.mode().isBlank() ? "FRAGE" : step.mode().strip().toUpperCase(Locale.ROOT);
        if (!MODES.contains(mode)) throw new InvalidAgent("Unbekannter Modus.");
        List<Long> sources = step.sources() == null ? List.of() : step.sources();
        if (sources.size() > MAX_SOURCES_PER_STEP) throw new InvalidAgent("Zu viele Quellen in einem Schritt.");
        for (Long source : sources) {
            if (source == null || source <= 0) throw new InvalidAgent("Ungültige Quelle.");
        }
        return new AgentStep(type, requireText(step.prompt(), "Frage", MAX_PROMPT), mode, List.copyOf(sources));
    }

    private static String requireText(@Nullable String value, String field, int max) {
        if (value == null || value.isBlank()) throw new InvalidAgent(field + " ist erforderlich.");
        String stripped = value.strip();
        if (stripped.length() > max) throw new InvalidAgent(field + " ist zu lang.");
        return stripped;
    }

    public static final class InvalidAgent extends RuntimeException {
        public InvalidAgent(String message) { super(message); }
    }
}
