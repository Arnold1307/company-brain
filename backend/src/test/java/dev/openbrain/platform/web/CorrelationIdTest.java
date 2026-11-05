package dev.openbrain.platform.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Security is left out: this slice tests correlation ids and problem details, not access rules. */
@WebMvcTest(
        controllers = CorrelationIdTest.ProbeController.class,
        excludeAutoConfiguration = {
            SecurityAutoConfiguration.class,
            ServletWebSecurityAutoConfiguration.class,
            SecurityFilterAutoConfiguration.class,
            UserDetailsServiceAutoConfiguration.class
        })
@Import({CorrelationFilter.class, ProblemDetailsAdvice.class, CorrelationIdTest.ProbeController.class})
class CorrelationIdTest {

    @RestController
    static class ProbeController {
        @GetMapping("/probe/ok")
        String ok() {
            return MDC.get(CorrelationFilter.MDC_KEY);
        }

        @GetMapping("/probe/fail")
        String fail() {
            throw new IllegalStateException("boom");
        }
    }

    @Autowired
    MockMvc mvc;

    @Test
    void responseCarriesGeneratedCorrelationIdAndMdcIsSetDuringRequest() throws Exception {
        var result = mvc.perform(get("/probe/ok")).andExpect(status().isOk()).andReturn();

        String header = result.getResponse().getHeader(CorrelationFilter.HEADER);
        assertThat(header).isNotBlank();
        assertThat(result.getResponse().getContentAsString()).isEqualTo(header);
        assertThat(MDC.get(CorrelationFilter.MDC_KEY)).isNull();
    }

    @Test
    void incomingCorrelationIdIsReused() throws Exception {
        mvc.perform(get("/probe/ok").header(CorrelationFilter.HEADER, "abc-123"))
                .andExpect(header().string(CorrelationFilter.HEADER, "abc-123"));
    }

    @Test
    void unsafeIncomingCorrelationIdIsReplaced() throws Exception {
        var result = mvc.perform(get("/probe/ok").header(CorrelationFilter.HEADER, "bad value\twith spaces"))
                .andReturn();
        assertThat(result.getResponse().getHeader(CorrelationFilter.HEADER))
                .isNotBlank()
                .doesNotContain(" ");
    }

    @Test
    void problemDetailsReturnsSameCorrelationId() throws Exception {
        var result = mvc.perform(get("/probe/fail"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.correlationId").isNotEmpty())
                .andReturn();

        String header = result.getResponse().getHeader(CorrelationFilter.HEADER);
        assertThat(result.getResponse().getContentAsString()).contains("\"correlationId\":\"" + header + "\"");
        assertThat(result.getResponse().getContentAsString()).doesNotContain("boom");
    }

    @Test
    void unknownRouteKeepsNotFoundStatusAndCarriesCorrelationId() throws Exception {
        var result = mvc.perform(get("/probe/does-not-exist"))
                .andExpect(status().isNotFound())
                .andReturn();

        String header = result.getResponse().getHeader(CorrelationFilter.HEADER);
        assertThat(header).isNotBlank();
        assertThat(result.getResponse().getContentAsString()).contains("\"correlationId\":\"" + header + "\"");
    }

    @Test
    void wrongMethodKeepsMethodNotAllowedStatusAndCarriesCorrelationId() throws Exception {
        var result = mvc.perform(post("/probe/ok"))
                .andExpect(status().isMethodNotAllowed())
                .andReturn();

        String header = result.getResponse().getHeader(CorrelationFilter.HEADER);
        assertThat(header).isNotBlank();
        assertThat(result.getResponse().getContentAsString()).contains("\"correlationId\":\"" + header + "\"");
    }
}
