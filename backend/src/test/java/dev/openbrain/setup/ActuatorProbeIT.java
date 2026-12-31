package dev.openbrain.setup;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.openbrain.PostgresTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * WS-25 T8 / AK-4: Ohne Ereignis-Konfiguration ist sdlcEvents DOWN, /actuator/health damit 503,
 * die Readiness-Probe bleibt UP und ist anonym erreichbar.
 */
@AutoConfigureMockMvc
@TestPropertySource(properties = "open-brain.config=")
class ActuatorProbeIT extends PostgresTestBase {

    @Autowired
    private MockMvc mvc;

    @Test
    void readinessStaysUpWhileEventsAreUnconfigured() throws Exception {
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
    }

    @Test
    void overallHealthIsDownWhileEventsAreUnconfigured() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isServiceUnavailable());
    }
}
