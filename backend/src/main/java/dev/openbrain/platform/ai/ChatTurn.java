package dev.openbrain.platform.ai;

/** One conversation turn, with role limited to system, user, or assistant. */
public record ChatTurn(String role, String content) {
    public ChatTurn {
        if (!java.util.Set.of("system", "user", "assistant").contains(role)) {
            throw new IllegalArgumentException("unsupported chat role");
        }
    }
}
