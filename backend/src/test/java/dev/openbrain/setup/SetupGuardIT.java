package dev.openbrain.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.openbrain.PostgresTestBase;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
// sdlcEvents ist nur UP, wenn der Ereignisempfänger konfiguriert ist; healthOpen erwartet 200.
@TestPropertySource(properties = {
        "open-brain.config=",
        "open-brain.events.url=http://127.0.0.1:9",
        "open-brain.events.token=test-token-not-real",
        "open-brain.events.tenant-id=a1a1a1a1-0000-4000-8000-000000000001"
})
class SetupGuardIT extends PostgresTestBase {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void clearUsers() {
        jdbc.update("delete from spring_session");
        jdbc.update("delete from auth_event");
        jdbc.update("delete from user_token");
        jdbc.update("delete from app_user");
    }

    @Test
    void apiBlockedUntilSetup() throws Exception {
        mvc.perform(get("/api/me"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SETUP_REQUIRED"));
    }

    @Test
    void gitlabWebhookBlockedWithoutBodyUntilSetup() throws Exception {
        var res = mvc.perform(post("/hooks/gitlab").content("{}")).andExpect(status().isServiceUnavailable()).andReturn();
        assertThat(res.getResponse().getContentAsString()).isEmpty();
    }

    @Test
    void agentWebhookBlockedWithoutBodyUntilSetup() throws Exception {
        var res = mvc.perform(post("/hooks/agents/demo-token").content("{}"))
                .andExpect(status().isServiceUnavailable())
                .andReturn();
        assertThat(res.getResponse().getContentAsString()).isEmpty();
    }

    @Test
    void setupStatusOpen() throws Exception {
        mvc.perform(get("/api/setup"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.required").value(true))
                .andExpect(jsonPath("$.adminExists").value(false))
                .andExpect(jsonPath("$.adminAuthenticated").value(false));
    }

    @Test
    void healthOpen() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
    }

    @Test
    void spaStillServed() throws Exception {
        mvc.perform(get("/einrichtung")).andExpect(status().isOk());
    }
}
