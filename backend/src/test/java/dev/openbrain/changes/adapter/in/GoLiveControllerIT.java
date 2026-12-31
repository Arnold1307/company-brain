package dev.openbrain.changes.adapter.in;

import static dev.openbrain.identity.AccessScopeTestSupport.scopeOfAs;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.changes.application.GetGoLiveView;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.SecurityFilterAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(controllers = GoLiveController.class, excludeAutoConfiguration = {
        SecurityAutoConfiguration.class, ServletWebSecurityAutoConfiguration.class,
        SecurityFilterAutoConfiguration.class, UserDetailsServiceAutoConfiguration.class })
@AutoConfigureMockMvc(addFilters = false)
class GoLiveControllerIT {
    private static final UserId USER_ID = new UserId(72);
    private static final CurrentUser USER = new CurrentUser(USER_ID, "person@example.test", "Person", Role.USER);
    private static final SourceId VAULT = new SourceId(1);
    private static final SourceId SHOP = new SourceId(2);

    @Autowired MockMvc mvc;
    @MockitoBean GetGoLiveView goLive;
    @MockitoBean AccessScopeResolver scopes;

    @Test
    void foreignProjectIs404() throws Exception {
        when(scopes.resolve(USER_ID)).thenReturn(scopeOfAs(USER_ID, VAULT));
        when(goLive.get(any(), eq(SHOP))).thenThrow(new GetGoLiveView.ProjectNotFound());

        mvc.perform(get("/api/projects/" + SHOP.value() + "/go-live").requestAttr("identity.currentUser", USER))
                .andExpect(status().isNotFound());
    }
}
