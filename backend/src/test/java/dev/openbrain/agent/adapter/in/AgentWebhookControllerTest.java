package dev.openbrain.agent.adapter.in;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.openbrain.agent.application.AgentService;
import dev.openbrain.agent.application.AgentService.WebhookOutcome;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AgentWebhookControllerTest {

    @Test
    void returnsAcceptedIdOrProblemDetailForWebhookOutcomes() throws Exception {
        AgentService agents = mock(AgentService.class);
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new AgentWebhookController(agents)).build();

        when(agents.triggerWebhook("tok-1", "{\"ok\":true}", "sha256=good"))
                .thenReturn(new WebhookOutcome.Accepted(99L));
        mvc.perform(post("/hooks/agents/tok-1")
                        .header("X-Agent-Signature-256", "sha256=good")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ok\":true}"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.id").value(99));

        when(agents.triggerWebhook("tok-1", "{}", "sha256=bad"))
                .thenReturn(new WebhookOutcome.Rejected(401, "AGENT_WEBHOOK_UNAUTHORIZED",
                        "Webhook-Signatur oder Token ist ungültig."));
        mvc.perform(post("/hooks/agents/tok-1")
                        .header("X-Agent-Signature-256", "sha256=bad")
                        .content("{}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("AGENT_WEBHOOK_UNAUTHORIZED"))
                .andExpect(jsonPath("$.detail").value("Webhook-Signatur oder Token ist ungültig."));
    }
}
