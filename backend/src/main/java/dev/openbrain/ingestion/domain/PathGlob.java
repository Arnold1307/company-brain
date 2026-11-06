package dev.openbrain.ingestion.domain;

import java.util.regex.Pattern;

/** Path patterns as used in the configuration (readme, docs, vault include and exclude). */
public final class PathGlob {

    private PathGlob() {}

    /** {@code **}/ matches zero or more directories, {@code *} and {@code ?} stay inside one path segment. */
    public static Pattern toRegex(String glob) {
        String g = glob.startsWith("/") ? glob.substring(1) : glob;
        if (g.endsWith("/")) {
            g = g + "**";
        }
        StringBuilder regex = new StringBuilder();
        for (int i = 0; i < g.length(); i++) {
            char c = g.charAt(i);
            if (c == '*' && i + 1 < g.length() && g.charAt(i + 1) == '*') {
                boolean slashFollows = i + 2 < g.length() && g.charAt(i + 2) == '/';
                regex.append(slashFollows ? "(?:.*/)?" : ".*");
                i += slashFollows ? 2 : 1;
            } else if (c == '*') {
                regex.append("[^/]*");
            } else if (c == '?') {
                regex.append("[^/]");
            } else {
                regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return Pattern.compile(regex.toString());
    }
}
