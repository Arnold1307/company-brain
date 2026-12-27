package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.application.PersonalMcpTokens;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
class PersonalMcpSecurity {
    @Bean
    @Order(1)
    SecurityFilterChain personalMcpChain(HttpSecurity http, PersonalMcpTokens tokens) throws Exception {
        return http.securityMatcher(request -> {
                    String auth = request.getHeader("Authorization");
                    return "POST".equals(request.getMethod())
                            && request.getRequestURI().equals(request.getContextPath() + "/mcp")
                            && auth != null && auth.startsWith("Bearer ");
                })
                .csrf(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth.anyRequest().authenticated())
                .addFilterBefore(new TokenFilter(tokens), AnonymousAuthenticationFilter.class)
                .build();
    }

    private static class TokenFilter extends OncePerRequestFilter {
        private final PersonalMcpTokens tokens;

        TokenFilter(PersonalMcpTokens tokens) { this.tokens = tokens; }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            var user = tokens.authenticate(request.getHeader("Authorization").substring("Bearer ".length()));
            if (user.isEmpty()) {
                response.sendError(HttpStatus.UNAUTHORIZED.value());
                return;
            }
            var current = user.get();
            request.setAttribute(SessionAttributes.CURRENT_USER, current);
            var authentication = UsernamePasswordAuthenticationToken.authenticated(
                    Long.toString(current.id().value()), null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + current.role().name())));
            var context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(authentication);
            SecurityContextHolder.setContext(context);
            chain.doFilter(request, response);
        }
    }
}
