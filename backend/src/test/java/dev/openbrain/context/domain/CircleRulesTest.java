package dev.openbrain.context.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class CircleRulesTest {

    @Test void payloadWithAuthTokenIsRefused() {
        assertThatThrownBy(() -> CircleRules.payload("{\"url\":\"https://x\",\"authToken\":\"abc\"}"))
                .isInstanceOf(CircleRules.InvalidCircle.class)
                .hasMessageContaining("MCP-Token");
    }

    @Test void payloadWithSnakeCaseSecretIsRefused() {
        assertThatThrownBy(() -> CircleRules.payload("{\"auth_token\" : \"abc\"}"))
                .isInstanceOf(CircleRules.InvalidCircle.class);
    }

    @Test void plainPayloadPassesAndBlankBecomesEmptyObject() {
        assertThat(CircleRules.payload("{\"systemPrompt\":\"Sei knapp\"}")).isEqualTo("{\"systemPrompt\":\"Sei knapp\"}");
        assertThat(CircleRules.payload("  ")).isEqualTo("{}");
    }

    @Test void unknownItemTypeIsRefused() {
        assertThatThrownBy(() -> CircleRules.itemType("shell")).isInstanceOf(CircleRules.InvalidCircle.class);
        assertThat(CircleRules.itemType(" Skill ")).isEqualTo("skill");
    }

    @Test void tooManyItemsAreRefused() {
        assertThatThrownBy(() -> CircleRules.checkItems(CircleRules.MAX_ITEMS + 1))
                .isInstanceOf(CircleRules.InvalidCircle.class);
    }

    @Test void blankNameIsRefused() {
        assertThatThrownBy(() -> CircleRules.requireName("   ")).isInstanceOf(CircleRules.InvalidCircle.class);
    }
}
