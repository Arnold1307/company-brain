package dev.openbrain.wiki.adapter.out;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.net.http.HttpClient;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class WikiEventHttpAdapterTest {
    private static final UUID EVENT_ID = UUID.fromString("c2d7e9f1-4a6b-4c8d-9e0f-1a2b3c4d5e6f");
    private static final String TENANT = "a1a1a1a1-0000-4000-8000-000000000001";
    private static final String BODY = "{\"event_type\":\"wiki.updated\"}";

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
    void sendsEventIdAndCredentialsAndReturnsStatus() throws Exception {
        server.stubFor(post(urlEqualTo("/api/v1/events"))
                .willReturn(aResponse().withStatus(201).withBody("{\"status\":\"accepted\"}")));

        WikiEventHttpAdapter adapter = new WikiEventHttpAdapter(
                HttpClient.newHttpClient(), server.baseUrl(), "mcp-service-secret", TENANT);

        assertThat(adapter.post(EVENT_ID, BODY)).isEqualTo(201);
        server.verify(postRequestedFor(urlEqualTo("/api/v1/events"))
                .withHeader("X-Company-Mcp-Token", equalTo("mcp-service-secret"))
                .withHeader("X-SDLC-Tenant-Id", equalTo(TENANT))
                .withHeader("X-SDLC-Event-Id", equalTo(EVENT_ID.toString())));
    }

    @Test
    void returnsErrorStatusWithoutThrowing() throws Exception {
        server.stubFor(post(urlEqualTo("/api/v1/events")).willReturn(aResponse().withStatus(401)));

        WikiEventHttpAdapter adapter = new WikiEventHttpAdapter(
                HttpClient.newHttpClient(), server.baseUrl(), "mcp-service-secret", TENANT);

        assertThat(adapter.post(EVENT_ID, BODY)).isEqualTo(401);
    }

    @Test
    void throwsWhenCompanyMcpIsUnreachable() {
        WireMockServer gone = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        gone.start();
        String deadUrl = gone.baseUrl();
        gone.stop();

        WikiEventHttpAdapter adapter = new WikiEventHttpAdapter(
                HttpClient.newHttpClient(), deadUrl, "mcp-service-secret", TENANT);

        assertThatThrownBy(() -> adapter.post(EVENT_ID, BODY)).isInstanceOf(java.io.IOException.class);
    }

    @Test
    void reportsMissingSettingNamesWithoutValues() {
        assertThat(new WikiEventHttpAdapter(HttpClient.newHttpClient(), "", "", "").missingSettings())
                .isEqualTo("COMPANY_MCP_EVENTS_URL COMPANY_MCP_SERVICE_TOKEN COMPANY_MCP_TENANT_ID");
        assertThat(new WikiEventHttpAdapter(HttpClient.newHttpClient(), server.baseUrl(), " ", TENANT).configured())
                .isFalse();
        assertThat(new WikiEventHttpAdapter(HttpClient.newHttpClient(), server.baseUrl(), "s", TENANT).configured())
                .isTrue();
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
}
