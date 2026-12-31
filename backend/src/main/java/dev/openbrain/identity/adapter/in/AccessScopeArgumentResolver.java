package dev.openbrain.identity.adapter.in;

import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.AccessScopeResolver;
import dev.openbrain.identity.CurrentUser;
import dev.openbrain.identity.application.IdentityException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Lets controllers take {@link AccessScope} as a parameter: the scope of the signed-in person of the request, resolved
 * anew for every request (the resolver caches). Without a valid GitLab connection the request answers 403
 * {@code GITLAB_CONNECTION_REQUIRED} and the session stays.
 */
@Configuration(proxyBeanMethods = false)
class AccessScopeArgumentResolver implements WebMvcConfigurer, HandlerMethodArgumentResolver {

    /** Looked up per request, so web slice tests of other modules do not need the resolver. */
    private final ObjectProvider<AccessScopeResolver> resolver;

    AccessScopeArgumentResolver(ObjectProvider<AccessScopeResolver> resolver) {
        this.resolver = resolver;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(this);
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return parameter.getParameterType().equals(AccessScope.class);
    }

    @Override
    public AccessScope resolveArgument(
            MethodParameter parameter,
            @Nullable ModelAndViewContainer container,
            NativeWebRequest request,
            @Nullable WebDataBinderFactory binderFactory) {
        if (request.getAttribute(SessionAttributes.CURRENT_USER, RequestAttributes.SCOPE_REQUEST)
                instanceof CurrentUser user) {
            return resolver.getObject().resolve(user.id());
        }
        throw new IdentityException(IdentityException.Code.UNAUTHENTICATED);
    }
}
