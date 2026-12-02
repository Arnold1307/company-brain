package dev.openbrain.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.openbrain.PostgresTestBase;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

@AutoConfigureMockMvc
@TestPropertySource(properties = "open-brain.config=")
class SetupAdminIT extends PostgresTestBase {

    private static final String VALID_PW = "LangesSicheresPasswort2026!";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SetupCode setupCode;

    @BeforeEach
    void clearUsers() {
        jdbc.update("delete from spring_session");
        jdbc.update("delete from auth_event");
        jdbc.update("delete from user_token");
        jdbc.update("delete from app_user");
    }

    @Test
    void wrongCodeReturns403SetupCodeInvalid() throws Exception {
        mvc.perform(post("/api/setup/admin")
                        .header("X-Setup-Code", "WRONGCOD")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"admin@firma.de","name":"Admin","password":"%s"}
                                """.formatted(VALID_PW)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SETUP_CODE_INVALID"));
    }

    @Test
    void validCodeCreatesActiveAdminAndLogsInAndSecondCallReturns409SetupDone() throws Exception {
        var res = mvc.perform(post("/api/setup/admin")
                        .header("X-Setup-Code", setupCode.current())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"admin@firma.de","name":"Admin","password":"%s"}
                                """.formatted(VALID_PW)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value("admin@firma.de"))
                .andExpect(jsonPath("$.role").value("ADMIN"))
                .andReturn();

        var sessionCookie = java.util.Objects.requireNonNull(res.getResponse().getCookie("SESSION"));
        assertThat(jdbc.queryForObject(
                        "select count(*) from app_user where email='admin@firma.de' and role='ADMIN' and status='ACTIVE'",
                        Integer.class))
                .isEqualTo(1);

        mvc.perform(get("/api/setup"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.adminExists").value(true))
                .andExpect(jsonPath("$.adminAuthenticated").value(false));

        mvc.perform(get("/api/setup").cookie(sessionCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.adminExists").value(true))
                .andExpect(jsonPath("$.adminAuthenticated").value(true));

        mvc.perform(post("/api/setup/admin")
                        .header("X-Setup-Code", setupCode.current())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"admin2@firma.de","name":"Admin 2","password":"%s"}
                                """.formatted(VALID_PW)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SETUP_DONE"));
    }

    @Test
    void concurrentAdminCreationAllowsOnlyOneAdmin() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        String code = setupCode.current();
        try (var pool = Executors.newFixedThreadPool(2)) {
            CompletableFuture<Integer> first = CompletableFuture.supplyAsync(
                    () -> {
                        try {
                            ready.countDown();
                            start.await(5, TimeUnit.SECONDS);
                            return mvc.perform(post("/api/setup/admin")
                                            .header("X-Setup-Code", code)
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content("""
                                                    {"email":"a1@firma.de","name":"A1","password":"%s"}
                                                    """.formatted(VALID_PW)))
                                    .andReturn()
                                    .getResponse()
                                    .getStatus();
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    },
                    pool);
            CompletableFuture<Integer> second = CompletableFuture.supplyAsync(
                    () -> {
                        try {
                            ready.countDown();
                            start.await(5, TimeUnit.SECONDS);
                            return mvc.perform(post("/api/setup/admin")
                                            .header("X-Setup-Code", code)
                                            .contentType(MediaType.APPLICATION_JSON)
                                            .content("""
                                                    {"email":"a2@firma.de","name":"A2","password":"%s"}
                                                    """.formatted(VALID_PW)))
                                    .andReturn()
                                    .getResponse()
                                    .getStatus();
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    },
                    pool);
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Integer> statuses = List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
            assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        }
        assertThat(jdbc.queryForObject("select count(*) from app_user where role='ADMIN'", Integer.class))
                .isEqualTo(1);
    }
}
