package dev.openbrain.platform.ai;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Renders trusted prompt templates with escaped plain-text variables. */
public final class PromptLibrary {
    private static final Pattern VARIABLE = Pattern.compile("\\{\\{([A-Za-z0-9_.-]+)}}");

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
}
