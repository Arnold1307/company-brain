package dev.openbrain.agent.domain;

import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One step of an agent. {@code type} is {@code ASK} (a question answered from the owner's readable sources), {@code mode}
 * is one of the chat modes, and {@code sources} are the source ids the step asks for.
 */
public record AgentStep(@Nullable String type, @Nullable String prompt, @Nullable String mode,
        @Nullable List<Long> sources) {}
