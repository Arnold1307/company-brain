package dev.openbrain.wiki.adapter.out;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import dev.openbrain.wiki.domain.WikiRefRules;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class WikiEventHttpAdapterTest {
    private WireMockServer server;

    @BeforeEach
    void startWireMock() {
        server = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        server.start();
    }

    @AfterEach
    void stopWireMock() {
        server.stop();
    }

    @Test
    void skipsWhenNotConfiguredAndDeliversToCompanyMcpWhenConfigured() {
        JsonMapper json = JsonMapper.builder().build();
        Map<String, Object> envelope = WikiRefRules.buildWikiUpdatedEvent(
                "c2d7e9f1-4a6b-4c8d-9e0f-1a2b3c4d5e6f",
                "e1f0a9b8c7d6e5f4a3b2c1d0e9f8a7b6",
                Instant.parse("2026-11-21T14:00:00Z"),
                "passwd-reset.md",
                "9f2c4a1b",
                new WikiRefRules.SpecRef("SPEC-GP-PASSWD", "1", "sha256:" + "c".repeat(64)));

        WikiEventHttpAdapter unconfigured = new WikiEventHttpAdapter(json, "", "", "");
        assertThat(unconfigured.publishWikiUpdated(envelope)).isEqualTo("skipped");

        server.stubFor(post(urlEqualTo("/api/v1/events"))
                .willReturn(aResponse().withStatus(201).withBody("{\"status\":\"accepted\"}")));

        WikiEventHttpAdapter configured = new WikiEventHttpAdapter(
                json, server.baseUrl(), "mcp-service-secret", "a1a1a1a1-0000-4000-8000-000000000001");
        assertThat(configured.publishWikiUpdated(envelope)).isEqualTo("sent");

        server.verify(postRequestedFor(urlEqualTo("/api/v1/events"))
                .withHeader("X-Company-Mcp-Token", equalTo("mcp-service-secret"))
                .withHeader("X-SDLC-Tenant-Id", equalTo("a1a1a1a1-0000-4000-8000-000000000001"))
                .withRequestBody(matchingJsonPath("$.event_type", equalTo("wiki.updated")))
                .withRequestBody(matchingJsonPath("$.source.system", equalTo("company-brain")))
                .withRequestBody(matchingJsonPath("$.payload.page", equalTo("passwd-reset.md"))));

        server.stubFor(post(urlEqualTo("/api/v1/events"))
                .willReturn(aResponse().withStatus(401)));
        assertThat(configured.publishWikiUpdated(envelope)).isEqualTo("failed");
    }

    @Test
    void skipsWhenAnySettingIsMissing() {
        JsonMapper json = JsonMapper.builder().build();
        Map<String, Object> envelope = sampleEnvelope();

        WikiEventHttpAdapter withoutTenant = new WikiEventHttpAdapter(
                json, server.baseUrl(), "mcp-service-secret", "");
        assertThat(withoutTenant.publishWikiUpdated(envelope)).isEqualTo("skipped");

        WikiEventHttpAdapter withoutToken = new WikiEventHttpAdapter(
                json, server.baseUrl(), " ", "a1a1a1a1-0000-4000-8000-000000000001");
        assertThat(withoutToken.publishWikiUpdated(envelope)).isEqualTo("skipped");

        server.verify(0, postRequestedFor(urlEqualTo("/api/v1/events")));
    }

    @Test
    void reportsFailedOnServerError() {
        server.stubFor(post(urlEqualTo("/api/v1/events"))
                .willReturn(aResponse().withStatus(500)));
        WikiEventHttpAdapter adapter = configuredAdapter();
        assertThat(adapter.publishWikiUpdated(sampleEnvelope())).isEqualTo("failed");
    }

    @Test
    void reportsFailedWhenCompanyMcpIsUnreachable() {
        WireMockServer gone = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        gone.start();
        String deadUrl = gone.baseUrl();
        gone.stop();

        WikiEventHttpAdapter adapter = new WikiEventHttpAdapter(
                JsonMapper.builder().build(), deadUrl, "mcp-service-secret",
                "a1a1a1a1-0000-4000-8000-000000000001");
        assertThat(adapter.publishWikiUpdated(sampleEnvelope())).isEqualTo("failed");
    }

    @Test
    void normalizesEndpointToEventsPath() {
        assertThat(WikiEventHttpAdapter.normalizeEndpoint("http://mcp:8080"))
                .isEqualTo("http://mcp:8080/api/v1/events");
        assertThat(WikiEventHttpAdapter.normalizeEndpoint("http://mcp:8080/"))
                .isEqualTo("http://mcp:8080/api/v1/events");
        assertThat(WikiEventHttpAdapter.normalizeEndpoint("http://mcp:8080/api/v1/events/"))
                .isEqualTo("http://mcp:8080/api/v1/events");
    }

    private WikiEventHttpAdapter configuredAdapter() {
        return new WikiEventHttpAdapter(
                JsonMapper.builder().build(), server.baseUrl(), "mcp-service-secret",
                "a1a1a1a1-0000-4000-8000-000000000001");
    }

    private static Map<String, Object> sampleEnvelope() {
        return WikiRefRules.buildWikiUpdatedEvent(
                "c2d7e9f1-4a6b-4c8d-9e0f-1a2b3c4d5e6f",
                "e1f0a9b8c7d6e5f4a3b2c1d0e9f8a7b6",
                Instant.parse("2026-11-21T14:00:00Z"),
                "passwd-reset.md",
                "9f2c4a1b",
                new WikiRefRules.SpecRef("SPEC-GP-PASSWD", "1", "sha256:" + "c".repeat(64)));
    }
}
