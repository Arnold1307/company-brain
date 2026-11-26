package dev.openbrain.platform.ai;

import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanContext;
import java.io.IOException;
import java.net.http.HttpRequest;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import okhttp3.Interceptor;
import org.slf4j.MDC;
import org.springframework.ai.openai.http.okhttp.OpenAiHttpClientBuilderCustomizer;
import org.springframework.boot.restclient.RestClientCustomizer;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * Headers for company-mcp {@code /llm/v1/*}. Spring AI 2.0 calls OpenAI through OkHttp, so the chat and embedding
 * models take {@link #httpCustomizer()}. {@link #restClientCustomizer()} applies the same headers to
 * {@code RestClient.Builder}. The setup probe uses {@link #apply(HttpRequest.Builder)}.
 */
public final class OpenBrainGatewayHeaders {

    public static final String HEADER_TOKEN = "X-Company-Mcp-Token";
    public static final String HEADER_TENANT = "X-SDLC-Tenant-Id";
    public static final String HEADER_DATA_CLASS = "X-SDLC-Data-Class";
    public static final String HEADER_SOURCE = "X-SDLC-Source";
    public static final String HEADER_TRACEPARENT = "traceparent";
    public static final String SOURCE = "company-brain";

    private static final Set<String> DATA_CLASSES = Set.of(
            "oeffentlich", "intern", "vertraulich", "personenbezogen");

    private final OpenBrainGatewayProperties properties;

    public OpenBrainGatewayHeaders(OpenBrainGatewayProperties properties) {
        this.properties = properties;
        dataClass();
        if (properties.isGateway()) {
            serviceToken();
            tenant();
        }
    }

    public boolean isGateway() {
        return properties.isGateway();
    }

    /** Provider ids ({@code /} or {@code :}) become the gateway alias. A plain alias is kept. */
    public String chatModel(String requested) {
        if (!properties.isGateway()) {
            return requested;
        }
        if (requested != null && !requested.isBlank()
                && requested.indexOf('/') < 0 && requested.indexOf(':') < 0) {
            return requested.trim();
        }
        String alias = properties.getAlias();
        return alias == null || alias.isBlank() ? "standard" : alias.trim();
    }

    /** Gateway embeddings always use the alias {@code embedding}. */
    public String embeddingModel(String requested) {
        if (!properties.isGateway()) {
            return requested;
        }
        return "embedding";
    }

    public OpenAiHttpClientBuilderCustomizer httpCustomizer() {
        return builder -> builder.interceptor(okHttpInterceptor());
    }

    public Interceptor okHttpInterceptor() {
        return chain -> {
            okhttp3.Request.Builder builder = chain.request().newBuilder();
            apply(new OkSink(builder), true);
            return chain.proceed(builder.build());
        };
    }

    public RestClientCustomizer restClientCustomizer() {
        ClientHttpRequestInterceptor interceptor = this::interceptRest;
        return builder -> builder.requestInterceptor(interceptor);
    }

    /** Adds the SDLC headers. In gateway mode the caller must not have set {@code Authorization} yet. */
    public void apply(HttpRequest.Builder builder) {
        apply(new JavaNetSink(builder), false);
    }

    private ClientHttpResponse interceptRest(
            org.springframework.http.HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        apply(new RestSink(request), true);
        return execution.execute(request, body);
    }

    private void apply(HeaderSink sink, boolean dropAuthorization) {
        sink.set(HEADER_DATA_CLASS, dataClass());
        sink.set(HEADER_SOURCE, SOURCE);
        sink.set(HEADER_TRACEPARENT, traceparent());
        if (!properties.isGateway()) {
            return;
        }
        if (dropAuthorization) {
            sink.remove("Authorization");
        }
        sink.set(HEADER_TOKEN, serviceToken());
        sink.set(HEADER_TENANT, tenant());
    }

    private String dataClass() {
        String value = properties.getDataClass();
        if (value == null || value.isBlank()) {
            return "vertraulich";
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (!DATA_CLASSES.contains(normalized)) {
            throw new IllegalStateException(
                    "OPEN_BRAIN_AI_DATA_CLASS muss oeffentlich, intern, vertraulich oder personenbezogen sein.");
        }
        return normalized;
    }

    private String serviceToken() {
        String token = properties.getToken();
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("OPEN_BRAIN_AI_GATEWAY_TOKEN fehlt.");
        }
        return token.trim();
    }

    private String tenant() {
        String tenant = properties.getTenantId();
        if (tenant == null || tenant.isBlank()) {
            throw new IllegalStateException("OPEN_BRAIN_AI_GATEWAY_TENANT_ID fehlt.");
        }
        try {
            return UUID.fromString(tenant.trim()).toString();
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("OPEN_BRAIN_AI_GATEWAY_TENANT_ID muss eine UUID sein.");
        }
    }

    private static String traceparent() {
        SpanContext context = Span.current().getSpanContext();
        if (context.isValid()) {
            String traceId = context.getTraceId();
            String spanId = context.getSpanId();
            if (traceId.matches("[0-9a-f]{32}") && spanId.matches("[0-9a-f]{16}")) {
                return "00-" + traceId + "-" + spanId + "-01";
            }
        }
        String mdcTrace = MDC.get("traceId");
        String mdcSpan = MDC.get("spanId");
        if (mdcTrace != null && mdcTrace.matches("[0-9a-f]{32}")
                && mdcSpan != null && mdcSpan.matches("[0-9a-f]{16}")) {
            return "00-" + mdcTrace + "-" + mdcSpan + "-01";
        }
        String random = UUID.randomUUID().toString().replace("-", "");
        String generatedSpan = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return "00-" + random + "-" + generatedSpan + "-01";
    }

    private interface HeaderSink {
        void set(String name, String value);

        void remove(String name);
    }

    private record OkSink(okhttp3.Request.Builder builder) implements HeaderSink {
        @Override
        public void set(String name, String value) {
            builder.header(name, value);
        }

        @Override
        public void remove(String name) {
            builder.removeHeader(name);
        }
    }

    private record RestSink(org.springframework.http.HttpRequest request) implements HeaderSink {
        @Override
        public void set(String name, String value) {
            request.getHeaders().set(name, value);
        }

        @Override
        public void remove(String name) {
            request.getHeaders().remove(name);
        }
    }

    private record JavaNetSink(HttpRequest.Builder builder) implements HeaderSink {
        @Override
        public void set(String name, String value) {
            builder.header(name, value);
        }

        @Override
        public void remove(String name) {
            // java.net.http.HttpRequest.Builder cannot remove a header. Callers omit Authorization.
        }
    }
}
