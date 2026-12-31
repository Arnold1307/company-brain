package dev.openbrain.platform.web;

import java.io.IOException;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.resource.PathResourceResolver;

/**
 * Serves static frontend assets and falls back to {@code classpath:/static/index.html} for client-side SPA routes.
 * Backend namespaces ({@code /api}, {@code /mcp}, {@code /hooks}, {@code /actuator}, {@code /v3}, {@code /swagger-ui})
 * and paths whose last segment contains a file extension keep returning 404 when missing.
 */
@Configuration(proxyBeanMethods = false)
class SpaFallbackConfig implements WebMvcConfigurer {

    private static final List<String> BACKEND_PREFIXES =
            List.of("api", "mcp", "hooks", "actuator", "v3", "swagger-ui");

    @Controller
    static class RootController {

        private static final Resource INDEX = new ClassPathResource("static/index.html");

        @GetMapping("/")
        ResponseEntity<Resource> index() {
            if (!INDEX.exists() || !INDEX.isReadable()) {
                return ResponseEntity.notFound().build();
            }
            return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(INDEX);
        }
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        registry.addResourceHandler("/**")
                .addResourceLocations("classpath:/static/")
                .resourceChain(true)
                .addResolver(new PathResourceResolver() {
                    @Override
                    protected @Nullable Resource getResource(String resourcePath, Resource location)
                            throws IOException {
                        Resource requested = location.createRelative(resourcePath);
                        if (requested.exists() && requested.isReadable()) {
                            return requested;
                        }
                        if (!isSpaRoute(resourcePath)) {
                            return null;
                        }
                        Resource index = location.createRelative("index.html");
                        return index.exists() && index.isReadable() ? index : null;
                    }
                });
    }

    private static boolean isSpaRoute(String resourcePath) {
        String normalized = resourcePath.startsWith("/") ? resourcePath.substring(1) : resourcePath;
        if (normalized.isEmpty()) {
            return true;
        }
        for (String prefix : BACKEND_PREFIXES) {
            if (normalized.equals(prefix) || normalized.startsWith(prefix + "/")) {
                return false;
            }
        }
        int lastSlash = normalized.lastIndexOf('/');
        String lastSegment = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        return !lastSegment.contains(".");
    }
}
