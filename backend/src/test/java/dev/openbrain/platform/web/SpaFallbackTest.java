package dev.openbrain.platform.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** Client-side routes of the SPA must serve index.html on direct access and reload; API paths and files must not. */
@WebMvcTest(
        useDefaultFilters = false,
        excludeAutoConfiguration = {
            SecurityAutoConfiguration.class,
            ServletWebSecurityAutoConfiguration.class,
            SecurityFilterAutoConfiguration.class,
            UserDetailsServiceAutoConfiguration.class
        })
@Import(SpaFallbackConfig.class)
class SpaFallbackTest {

    @Autowired
    MockMvc mvc;

    @Test
    void clientRoutesServeIndexHtml() throws Exception {
        for (String route : new String[] {"/", "/login", "/konto-einrichten", "/findings/42", "/admin/users"}) {
            mvc.perform(get(route)).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("<title>spa</title>")));
        }
    }

    @Test
    void unknownApiPathStays404() throws Exception {
        mvc.perform(get("/api/does-not-exist")).andExpect(status().isNotFound());
    }

    @Test
    void missingFileStays404() throws Exception {
        mvc.perform(get("/assets/missing.js")).andExpect(status().isNotFound());
    }
}
