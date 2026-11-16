package dev.openbrain.agent.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;

class AgentRulesTest {

    private static AgentStep ask(String prompt) {
        return new AgentStep("ASK", prompt, "FRAGE", List.of());
    }

    @Test void stepsAreRequiredAndBounded() {
        assertThatThrownBy(() -> AgentRules.steps(List.of())).isInstanceOf(AgentRules.InvalidAgent.class);
        assertThatThrownBy(() -> AgentRules.steps(null)).isInstanceOf(AgentRules.InvalidAgent.class);
        assertThatThrownBy(() -> AgentRules.steps(java.util.Collections.nCopies(AgentRules.MAX_STEPS + 1, ask("x"))))
                .isInstanceOf(AgentRules.InvalidAgent.class);
    }

    @Test void unknownStepTypeAndModeAndBlankPromptAreRefused() {
        assertThatThrownBy(() -> AgentRules.steps(List.of(new AgentStep("SHELL", "x", "FRAGE", List.of()))))
                .isInstanceOf(AgentRules.InvalidAgent.class);
        assertThatThrownBy(() -> AgentRules.steps(List.of(new AgentStep("ASK", "x", "CHAOS", List.of()))))
                .isInstanceOf(AgentRules.InvalidAgent.class);
        assertThatThrownBy(() -> AgentRules.steps(List.of(ask("  "))))
                .isInstanceOf(AgentRules.InvalidAgent.class);
    }

    @Test void triggerDefaultsToManualAndCronNeedsExpression() {
        assertThat(AgentRules.trigger(null)).isEqualTo("MANUAL");
        assertThat(AgentRules.trigger(" cron ")).isEqualTo("CRON");
        assertThatThrownBy(() -> AgentRules.cron("CRON", " ")).isInstanceOf(AgentRules.InvalidAgent.class);
        assertThat(AgentRules.cron("MANUAL", "0 8 * * *")).isNull();
    }

    @Test void runtimeIsBounded() {
        assertThat(AgentRules.runtimeMinutes(null)).isEqualTo(AgentRules.DEFAULT_RUNTIME_MIN);
        assertThatThrownBy(() -> AgentRules.runtimeMinutes(0)).isInstanceOf(AgentRules.InvalidAgent.class);
        assertThatThrownBy(() -> AgentRules.runtimeMinutes(AgentRules.MAX_RUNTIME_MIN + 1))
                .isInstanceOf(AgentRules.InvalidAgent.class);
    }
}
