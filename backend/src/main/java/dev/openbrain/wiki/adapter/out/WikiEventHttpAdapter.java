package dev.openbrain.wiki.adapter.out;

import dev.openbrain.wiki.application.port.WikiEventPort;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sends {@code wiki.updated} ({@code sdlc-event/v1}) to {@code company-mcp} ({@code POST /api/v1/events}) when
 * {@code open-brain.events.url}, {@code open-brain.events.token}, and {@code open-brain.events.tenant-id} are set.
 * Never logs the service token and never aborts the wiki page write on delivery errors.
 */
@Component
class WikiEventHttpAdapter implements WikiEventPort {
    private static final Logger LOG = LoggerFactory.getLogger(WikiEventHttpAdapter.class);
    private static final String EVENTS_PATH = "/api/v1/events";
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final JsonMapper json;
    private final HttpClient http;
    private final String eventsUrl;
    private final String serviceToken;
    private final String tenantId;
    private final AtomicLong undelivered = new AtomicLong();

    @Autowired
    WikiEventHttpAdapter(
            JsonMapper json,
            @Value("${open-brain.events.url:}") String eventsUrl,
            @Value("${open-brain.events.token:}") String serviceToken,
            @Value("${open-brain.events.tenant-id:}") String tenantId) {
        this(
                json,
                HttpClient.newBuilder().connectTimeout(TIMEOUT).build(),
                eventsUrl,
                serviceToken,
                tenantId);
    }

    WikiEventHttpAdapter(
            JsonMapper json, HttpClient http, String eventsUrl, String serviceToken, String tenantId) {
        this.json = json;
        this.http = http;
        this.eventsUrl = eventsUrl == null ? "" : eventsUrl.strip();
        this.serviceToken = serviceToken == null ? "" : serviceToken.strip();
        this.tenantId = tenantId == null ? "" : tenantId.strip();
    }

    @Override
    /** Zählt jede wiki.updated-Zustellung, die nicht gelungen ist (nicht konfiguriert, HTTP-Fehler, Abbruch). */
    public String publishWikiUpdated(Map<String, Object> eventEnvelope) {
        String result = send(eventEnvelope);
        if (!"sent".equals(result)) {
            undelivered.incrementAndGet();
        }
        return result;
    }

    private String send(Map<String, Object> eventEnvelope) {
        if (eventsUrl.isEmpty() || serviceToken.isEmpty() || tenantId.isEmpty()) {
            // Nur die Namen der fehlenden Einstellungen loggen, nie die Werte.
            LOG.warn("wiki.updated not delivered: missing {}", missingSettings());
            return "skipped";
        }
        String endpoint = normalizeEndpoint(eventsUrl);
        try {
            byte[] payload = json.writeValueAsString(eventEnvelope).getBytes(StandardCharsets.UTF_8);
            HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(TIMEOUT)
                    .header("Content-Type", "application/json")
                    .header("X-Company-Mcp-Token", serviceToken)
                    .header("X-SDLC-Tenant-Id", tenantId)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(payload))
                    .build();
            HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() == 200 || response.statusCode() == 201) {
                return "sent";
            }
            LOG.warn("wiki.updated delivery to {} answered HTTP {}", endpoint, response.statusCode());
            return "failed";
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.warn("wiki.updated delivery interrupted");
            return "failed";
        } catch (Exception e) {
            LOG.warn("wiki.updated delivery failed ({})", e.getClass().getSimpleName());
            return "failed";
        }
    }

    boolean configured() {
        return !eventsUrl.isEmpty() && !serviceToken.isEmpty() && !tenantId.isEmpty();
    }

    long undeliveredCount() {
        return undelivered.get();
    }

    String missingSettings() {
        StringBuilder missing = new StringBuilder();
        if (eventsUrl.isEmpty()) missing.append("COMPANY_MCP_EVENTS_URL ");
        if (serviceToken.isEmpty()) missing.append("COMPANY_MCP_SERVICE_TOKEN ");
        if (tenantId.isEmpty()) missing.append("COMPANY_MCP_TENANT_ID ");
        return missing.toString().strip();
    }

    static String normalizeEndpoint(String rawUrl) {
        String trimmed = rawUrl.strip().replaceAll("/+$", "");
        if (trimmed.endsWith(EVENTS_PATH)) {
            return trimmed;
        }
        return trimmed + EVENTS_PATH;
    }
}
