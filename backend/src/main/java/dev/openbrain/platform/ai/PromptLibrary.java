package dev.openbrain.platform.ai;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Loads trusted prompt templates from {@code classpath:prompts/} and renders them with plain-text variables. */
public final class PromptLibrary {
    /**
     * A template line consisting of this marker separates trusted instructions (above, sent as the system message)
     * from the untrusted data section (below, sent as a user message).
     */
    public static final String USER_DATA_MARKER = "<!-- user-data -->";
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{([A-Za-z0-9_.-]+)}}");
    private static final Pattern KEY = Pattern.compile("[a-z0-9][a-z0-9.-]*");

    /** Loads {@code prompts/<key>.md}; the key doubles as the prompt version. */
    public PromptRef load(String key) {
        if (key == null || !KEY.matcher(key).matches()) throw new IllegalArgumentException("invalid prompt key");
        try (InputStream in = PromptLibrary.class.getClassLoader().getResourceAsStream("prompts/" + key + ".md")) {
            if (in == null) throw new IllegalStateException("prompt not found: " + key);
            return new PromptRef(key, new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("prompt not readable: " + key, e);
        }
    }

    public String render(PromptRef ref, Map<String, Object> values) {
        Matcher matcher = VARIABLE.matcher(ref.template());
        StringBuffer result = new StringBuffer();
        while (matcher.find()) {
            Object value = values.get(matcher.group(1));
            if (value == null) throw new IllegalArgumentException("missing prompt variable: " + matcher.group(1));
            matcher.appendReplacement(result, Matcher.quoteReplacement(String.valueOf(value)));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    /** Renders the template and splits it at {@link #USER_DATA_MARKER}; without the marker everything is instruction. */
    public Rendered renderMessages(PromptRef ref, Map<String, Object> values) {
        String template = ref.template();
        int marker = template.indexOf(USER_DATA_MARKER);
        if (marker < 0) return new Rendered(render(ref, values), "");
        String instructions = template.substring(0, marker);
        String data = template.substring(marker + USER_DATA_MARKER.length());
        return new Rendered(render(new PromptRef(ref.key(), instructions.isBlank() ? " " : instructions), values).strip(),
                data.isBlank() ? "" : render(new PromptRef(ref.key(), data), values).strip());
    }

    /** Trusted instructions and the untrusted data section of one rendered prompt. */
    public record Rendered(String instructions, String userData) {}
}
