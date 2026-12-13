package dev.openbrain.wiki.adapter.out;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * HTTP-Transport für die Outbox: sendet einen gespeicherten {@code sdlc-event/v1}-Eintrag an
 * {@code company-mcp} ({@code POST /api/v1/events}). Die Konfiguration kommt aus
 * {@code open-brain.events.url}, {@code open-brain.events.token} und {@code open-brain.events.tenant-id}.
 * Loggt nie das Dienst-Token.
 */
@Component
class WikiEventHttpAdapter {
    static final String EVENT_ID_HEADER = "X-SDLC-Event-Id";
    private static final String EVENTS_PATH = "/api/v1/events";
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final HttpClient http;
    private final String eventsUrl;
    private final String serviceToken;
    private final String tenantId;

    @Autowired
    WikiEventHttpAdapter(
            @Value("${open-brain.events.url:}") String eventsUrl,
            @Value("${open-brain.events.token:}") String serviceToken,
            @Value("${open-brain.events.tenant-id:}") String tenantId) {
        this(HttpClient.newBuilder().connectTimeout(TIMEOUT).build(), eventsUrl, serviceToken, tenantId);
    }

    WikiEventHttpAdapter(HttpClient http, String eventsUrl, String serviceToken, String tenantId) {
        this.http = http;
        this.eventsUrl = eventsUrl == null ? "" : eventsUrl.strip();
        this.serviceToken = serviceToken == null ? "" : serviceToken.strip();
        this.tenantId = tenantId == null ? "" : tenantId.strip();
    }

    /**
     * Sendet den Eintrag und gibt den HTTP-Statuscode zurück. Wirft bei Transportfehlern eine Exception;
     * der Aufrufer entscheidet über Wiederholung.
     */
    int post(UUID eventId, String body) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(normalizeEndpoint(eventsUrl)))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("X-Company-Mcp-Token", serviceToken)
                .header("X-SDLC-Tenant-Id", tenantId)
                .header(EVENT_ID_HEADER, eventId.toString())
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<Void> response = http.send(request, HttpResponse.BodyHandlers.discarding());
        return response.statusCode();
    }

    boolean configured() {
        return !eventsUrl.isEmpty() && !serviceToken.isEmpty() && !tenantId.isEmpty();
    }

    /** Nur die Namen der fehlenden Einstellungen, nie die Werte. */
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
