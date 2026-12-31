package dev.openbrain.proposals.adapter.in;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.proposals.application.ListOpenProposals;
import dev.openbrain.proposals.application.ProposalFailure;
import dev.openbrain.proposals.application.PublishProposal;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.MethodParameter;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** The HTTP contract of POST /api/proposals: status codes, Problem Details codes and the role message. */
@WebMvcTest(controllers = ProposalController.class, excludeAutoConfiguration = {
        SecurityAutoConfiguration.class, ServletWebSecurityAutoConfiguration.class,
        SecurityFilterAutoConfiguration.class, UserDetailsServiceAutoConfiguration.class })
@AutoConfigureMockMvc(addFilters = false)
@Import(ProposalControllerIT.Config.class)
class ProposalControllerIT {
    private static final UserId USER_ID = new UserId(72);
    private static final CurrentUser USER = new CurrentUser(USER_ID, "mara@example.test", "Mara", Role.USER);
    private static final String BODY = """
            {"title":"Test","content":"# Test\\n","path":"","baseCommit":"%s","origin":"finding/42"}
            """.formatted("a".repeat(40));

    @TestConfiguration
    static class Config {
        @Bean WebMvcConfigurer currentUserForTest() {
            return new WebMvcConfigurer() {
                @Override public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
                    resolvers.add(new HandlerMethodArgumentResolver() {
                        @Override public boolean supportsParameter(MethodParameter parameter) {
                            return parameter.getParameterType() == CurrentUser.class;
                        }
                        @Override public @Nullable Object resolveArgument(MethodParameter parameter,
                                @Nullable ModelAndViewContainer container, NativeWebRequest request,
                                @Nullable WebDataBinderFactory binderFactory) { return USER; }
                    });
                }
            };
        }
    }

    @Autowired MockMvc mvc;
    @MockitoBean PublishProposal publish;
    @MockitoBean ListOpenProposals list;
    @MockitoBean AccessScopeResolver scopes;

    @Test
    void validSubmissionIsCreatedWithIdAndBranch() throws Exception {
        when(scopes.resolve(USER_ID)).thenReturn(scopeOfAs(USER_ID, new SourceId(10)));
        when(publish.publish(any(), any(), any())).thenReturn(
                new PublishProposal.Receipt(5, "open-brain/mara/test-abc123", "inbox/test-abc123.md", "b".repeat(40)));
        submit()
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(5))
                .andExpect(jsonPath("$.branch").value("open-brain/mara/test-abc123"));
    }

    @Test
    void guestRoleGetsForbiddenWithTheDeveloperRoleMessage() throws Exception {
        when(scopes.resolve(USER_ID)).thenReturn(scopeOfAs(USER_ID, new SourceId(10)));
        when(publish.publish(any(), any(), any())).thenThrow(new ProposalFailure(ProposalFailure.Code.NO_WRITE_RIGHTS));
        submit()
                .andExpect(status().isForbidden())
                .andExpect(header().string("Content-Type", containsString("application/problem+json")))
                .andExpect(jsonPath("$.code").value("NO_WRITE_RIGHTS"))
                .andExpect(jsonPath("$.detail").value(containsString("Rolle Developer")));
    }

    @Test
    void invalidRequestIsProblemDetailsBadRequest() throws Exception {
        when(scopes.resolve(USER_ID)).thenReturn(scopeOfAs(USER_ID, new SourceId(10)));
        when(publish.publish(any(), any(), any())).thenThrow(new ProposalFailure(ProposalFailure.Code.INVALID_REQUEST));
        submit()
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Content-Type", containsString("application/problem+json")))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void secretNamesTheLineInProblemDetails() throws Exception {
        when(scopes.resolve(USER_ID)).thenReturn(scopeOfAs(USER_ID, new SourceId(10)));
        when(publish.publish(any(), any(), any())).thenThrow(new ProposalFailure(ProposalFailure.Code.SECRET_FOUND, 2));
        submit()
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("SECRET_FOUND"))
                .andExpect(jsonPath("$.line").value(2));
    }

    @Test
    void vaultWithoutAccessIsNotFound() throws Exception {
        when(scopes.resolve(USER_ID)).thenReturn(scopeOfAs(USER_ID, new SourceId(10)));
        when(publish.publish(any(), any(), any())).thenThrow(new ProposalFailure(ProposalFailure.Code.VAULT_ACCESS_REQUIRED));
        submit()
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VAULT_ACCESS_REQUIRED"));
    }

    @Test
    void changedBaseIsConflict() throws Exception {
        when(scopes.resolve(USER_ID)).thenReturn(scopeOfAs(USER_ID, new SourceId(10)));
        when(publish.publish(any(), any(), any())).thenThrow(new ProposalFailure(ProposalFailure.Code.BASE_CHANGED));
        submit()
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("BASE_CHANGED"));
    }

    private org.springframework.test.web.servlet.ResultActions submit() throws Exception {
        return mvc.perform(post("/api/proposals").requestAttr("identity.currentUser", USER)
                .contentType("application/json").content(BODY));
    }
}
