package dev.openbrain.agent.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class AgentWebhookRulesTest {

    @Test
    void webhookTriggerIsAcceptedAndClearsCron() {
        assertThat(AgentRules.trigger("webhook")).isEqualTo("WEBHOOK");
        assertThat(AgentRules.cron("WEBHOOK", "* * * * *")).isNull();
    }

    @Test
    void signatureRoundTripAndConstantTimeChecksWork() {
        String sig = AgentRules.signWebhookPayload("top-secret", "{\"ok\":true}");
        assertThat(sig).startsWith("sha256=");
        assertThat(AgentRules.verifyWebhookSignature("top-secret", "{\"ok\":true}", sig)).isTrue();
        assertThat(AgentRules.verifyWebhookSignature("top-secret", "{\"ok\":true}", sig.toUpperCase(java.util.Locale.ROOT))).isTrue();
        assertThat(AgentRules.verifyWebhookSignature("top-secret", "{\"ok\":false}", sig)).isFalse();
        assertThat(AgentRules.verifyWebhookSignature("other", "{\"ok\":true}", sig)).isFalse();
        assertThat(AgentRules.verifyWebhookSignature("top-secret", "{\"ok\":true}", "md5=1234")).isFalse();
        assertThat(AgentRules.verifyWebhookSignature("top-secret", "{\"ok\":true}", null)).isFalse();
        assertThat(AgentRules.verifyWebhookSignature("", "{\"ok\":true}", sig)).isFalse();
    }

    @Test
    void signRejectsEmptySecretAndSanitizeBoundsInput() {
        assertThatThrownBy(() -> AgentRules.signWebhookPayload("", "{}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(AgentRules.sanitizeWebhookInput("   \n ")).isNull();
        String oversized = "a".repeat(AgentRules.MAX_WEBHOOK_INPUT + 25);
        assertThat(AgentRules.sanitizeWebhookInput(oversized)).hasSize(AgentRules.MAX_WEBHOOK_INPUT);
    }
}
