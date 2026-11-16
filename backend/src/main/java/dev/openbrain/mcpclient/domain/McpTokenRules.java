package dev.openbrain.mcpclient.domain;

import java.net.InetAddress;
import java.net.URI;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Pure validation rules for personal MCP tokens ({@code mcp_user_token}). Tokens are encrypted before persistence and
 * never returned in list responses, logs, or error messages. URLs must be {@code http} or {@code https} and may not
 * target loopback, link-local, or private network addresses unless explicitly allowed.
 */
public final class McpTokenRules {
    public static final int MAX_NAME = 255;
    public static final int MAX_URL = 2000;
    public static final int MAX_TOKEN = 4000;

    private McpTokenRules() {}

    public static String requireName(@Nullable String name) {
        return requireText(name, "Name", MAX_NAME);
    }

    public static String requireToken(@Nullable String token) {
        return requireText(token, "Token", MAX_TOKEN);
    }

    public static String requireMcpUrl(@Nullable String raw) {
        String url = requireText(raw, "MCP-URL", MAX_URL);
        checkHttpUrl(url, "MCP-URL", true);
        return url;
    }

    public static @Nullable String optionalWebsite(@Nullable String raw) {
        if (raw == null || raw.isBlank()) return null;
        String url = raw.strip();
        if (url.length() > MAX_URL) throw new InvalidMcpToken("Website-URL ist zu lang.");
        checkHttpUrl(url, "Website-URL", false);
        return url;
    }

    /**
     * Checks that {@code url} is a valid {@code http(s)} URL with a non-empty host. When {@code rejectPrivateHost} is
     * true, literal loopback, link-local, and RFC-1918 private addresses are rejected to prevent SSRF.
     */
    public static URI checkHttpUrl(String url, String field, boolean rejectPrivateHost) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException invalid) {
            throw new InvalidMcpToken(field + " ist keine gültige URL.");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) {
            throw new InvalidMcpToken(field + " muss mit http:// oder https:// beginnen.");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new InvalidMcpToken(field + " enthält keinen gültigen Host.");
        }
        if (uri.getUserInfo() != null) {
            throw new InvalidMcpToken(field + " darf keine Zugangsdaten in der URL enthalten.");
        }
        if (rejectPrivateHost && isBlockedHost(host.toLowerCase(Locale.ROOT))) {
            throw new InvalidMcpToken(field + " zeigt auf eine gesperrte lokale oder private Adresse.");
        }
        return uri;
    }

    private static boolean isBlockedHost(String host) {
        String bare = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
        if (bare.equals("localhost") || bare.endsWith(".localhost") || bare.endsWith(".local")
                || bare.equals("0.0.0.0") || bare.equals("::1") || bare.equals("0:0:0:0:0:0:0:1")) {
            return true;
        }
        // Check numeric IPv4 literals without triggering DNS resolution in domain rules.
        if (bare.matches("\\d+\\.\\d+\\.\\d+\\.\\d+")) {
            String[] parts = bare.split("\\.", -1);
            int a = Integer.parseInt(parts[0]);
            int b = Integer.parseInt(parts[1]);
            if (a == 10 || a == 127 || a == 0) return true;
            if (a == 169 && b == 254) return true;
            if (a == 172 && b >= 16 && b <= 31) return true;
            if (a == 192 && b == 168) return true;
        }
        if (bare.contains(":")) {
            try {
                InetAddress addr = InetAddress.getByName(host);
                if (addr.isLoopbackAddress() || addr.isLinkLocalAddress() || addr.isSiteLocalAddress()
                        || addr.isAnyLocalAddress()) {
                    return true;
                }
            } catch (java.net.UnknownHostException ignored) {
                return true;
            }
        }
        return false;
    }

    private static String requireText(@Nullable String value, String field, int max) {
        if (value == null || value.isBlank()) throw new InvalidMcpToken(field + " ist erforderlich.");
        String stripped = value.strip();
        if (stripped.length() > max) throw new InvalidMcpToken(field + " ist zu lang.");
        return stripped;
    }

    public static final class InvalidMcpToken extends RuntimeException {
        public InvalidMcpToken(String message) { super(message); }
    }
}
