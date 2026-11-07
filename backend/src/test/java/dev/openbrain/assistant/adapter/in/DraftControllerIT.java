package dev.openbrain.assistant.adapter.in;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.openbrain.assistant.application.DraftNote;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.proposals.application.port.VaultProposalPublisher;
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

@WebMvcTest(controllers = DraftController.class, excludeAutoConfiguration = {
        SecurityAutoConfiguration.class, ServletWebSecurityAutoConfiguration.class,
        SecurityFilterAutoConfiguration.class, UserDetailsServiceAutoConfiguration.class })
@AutoConfigureMockMvc(addFilters = false)
@Import(DraftControllerIT.Config.class)
class DraftControllerIT {
    private static final UserId USER_ID = new UserId(71);
    private static final CurrentUser USER = new CurrentUser(USER_ID, "person@example.test", "Person", Role.USER);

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
    @MockitoBean DraftNote drafts;
    @MockitoBean AccessScopeResolver scopes;
    @MockitoBean PublishProposal publish;
    @MockitoBean VaultProposalPublisher publisher;

    @Test
    void draftEndpointReturnsAnInMemoryDraftAndDoesNotPublish() throws Exception {
        when(scopes.resolve(USER_ID)).thenReturn(scopeOfAs(USER_ID, new SourceId(10)));
        when(drafts.draft(any(), eq(USER), any())).thenReturn(
                new DraftNote.Draft("inbox/test.md", "# Test\n", "", new CommitSha("a".repeat(40)), "Test"));

        mvc.perform(post("/api/drafts").requestAttr("identity.currentUser", USER).contentType("application/json")
                        .content("""
                                {"origin":{"kind":"CHAT","id":3},"targetPath":null}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.path").value("inbox/test.md"))
                .andExpect(jsonPath("$.title").value("Test"));

        verify(drafts).draft(any(), eq(USER), any());
        verifyNoInteractions(publish, publisher);
    }
}
