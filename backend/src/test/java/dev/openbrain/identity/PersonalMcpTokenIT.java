package dev.openbrain.identity;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import dev.openbrain.identity.application.SetAccountStatus;
import dev.openbrain.identity.domain.Account;
import dev.openbrain.knowledge.application.SearchKnowledge;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

class PersonalMcpTokenIT extends IdentityTestBase {
    @MockitoBean AccessScopeResolver scopes;
    @MockitoBean SearchKnowledge search;
    @Autowired SetAccountStatus accountStatus;

    @Test
    void tokenIsUserScopedRevocableAndCannotAuthenticateOtherEndpoints() throws Exception {
        UserId owner = createUser("owner@example.test", Role.USER, PW);
        createUser("other@example.test", Role.USER, PW);
        var ownerBrowser = browser();
        assertThat(ownerBrowser.signIn("owner@example.test", PW).status()).isEqualTo(200);
        var issued = ownerBrowser.post("/api/account/mcp-access-tokens", "{\"name\":\"ACTOR\"}");
        assertThat(issued.status()).isEqualTo(201);
        String secret = issued.text("token");
        long id = ((Number) java.util.Objects.requireNonNull(issued.json("metadata.id"))).longValue();
        assertThat(rawColumn("personal_mcp_token", "token_hash")).isNotEqualTo(secret);
        assertThat(ownerBrowser.get("/api/account/mcp-access-tokens").body()).doesNotContain(secret);

        var otherBrowser = browser();
        assertThat(otherBrowser.signIn("other@example.test", PW).status()).isEqualTo(200);
        assertThat(otherBrowser.delete("/api/account/mcp-access-tokens/" + id).status()).isEqualTo(404);
        when(scopes.resolve(owner)).thenReturn(scopeOfAs(owner));
        mvc.perform(post("/mcp").header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}"))
                .andExpect(status().isOk());
        verify(scopes).resolve(owner);
        mvc.perform(get("/api/session").header("Authorization", "Bearer " + secret))
                .andExpect(status().isUnauthorized());
        var session = new Cookie("SESSION", java.util.Objects.requireNonNull(ownerBrowser.sessionCookie()));
        mvc.perform(post("/mcp").cookie(session).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/mcp").cookie(session).header("Authorization", "Bearer invalid")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        assertThat(ownerBrowser.delete("/api/account/mcp-access-tokens/" + id).status()).isEqualTo(204);
        mvc.perform(post("/mcp").header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void expiredAndDeactivatedTokensAreRejected() throws Exception {
        UserId owner = createUser("expired@example.test", Role.USER, PW);
        var browser = browser();
        assertThat(browser.signIn("expired@example.test", PW).status()).isEqualTo(200);
        String secret = browser.post("/api/account/mcp-access-tokens", "{\"name\":\"ACTOR\"}").text("token");
        clock.plusDays(31);
        mvc.perform(post("/mcp").header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
        jdbc.update("update personal_mcp_token set expires_at = ? where user_id = ?",
                java.sql.Timestamp.from(clock.instant().plusSeconds(3600)), owner.value());
        jdbc.update("update app_user set status = 'DEACTIVATED' where id = ?", owner.value());
        mvc.perform(post("/mcp").header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void personalTokenCallsFileContextWithOwnersScope() throws Exception {
        UserId owner = createUser("context@example.test", Role.USER, PW);
        var browser = browser();
        assertThat(browser.signIn("context@example.test", PW).status()).isEqualTo(200);
        String secret = browser.post("/api/account/mcp-access-tokens", "{\"name\":\"ACTOR\"}").text("token");
        var scope = scopeOfAs(owner);
        when(scopes.resolve(owner)).thenReturn(scope);
        when(search.search(eq(scope), any())).thenReturn(List.of());

        var response = mvc.perform(post("/mcp").header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"jsonrpc":"2.0","id":1,"method":"tools/call",
                                 "params":{"name":"brain_context_for_files","arguments":{"paths":["src/A.java"]}}}
                                """))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(response).contains("\"jsonrpc\":\"2.0\"", "\"id\":1", "\"isError\":false",
                "\\\"src/A.java\\\":[]");
        verify(search, times(2)).search(eq(scope), any());
    }

    @Test
    void deactivationPermanentlyRevokesTokens() throws Exception {
        UserId adminId = createUser("admin@example.test", Role.ADMIN, PW);
        UserId owner = createUser("member@example.test", Role.USER, PW);
        var browser = browser();
        assertThat(browser.signIn("member@example.test", PW).status()).isEqualTo(200);
        String secret = browser.post("/api/account/mcp-access-tokens", "{\"name\":\"ACTOR\"}").text("token");
        var admin = new CurrentUser(adminId, "admin@example.test", "admin", Role.ADMIN);
        accountStatus.set(admin, owner, Account.Status.DEACTIVATED);
        accountStatus.set(admin, owner, Account.Status.ACTIVE);
        mvc.perform(post("/mcp").header("Authorization", "Bearer " + secret)
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }
}
