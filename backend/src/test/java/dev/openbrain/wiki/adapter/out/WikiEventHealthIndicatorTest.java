package dev.openbrain.wiki.adapter.out;

import java.net.http.HttpClient;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** WS-25 T8 / AK-4: sdlcEvents ist DOWN mit den fehlenden Einstellungsnamen, solange company-mcp nicht konfiguriert ist. */
class WikiEventHealthIndicatorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void reportsDownWithMissingSettingNamesAndCountsUndeliveredEvents() {
        WikiEventHttpAdapter adapter = new WikiEventHttpAdapter(JSON, HttpClient.newHttpClient(), "", "", "");

        assertThat(adapter.publishWikiUpdated(Map.of("event_id", "e-1"))).isEqualTo("skipped");

        Health health = new WikiEventHealthIndicator(adapter).health();
        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails())
                .containsEntry("missing", "COMPANY_MCP_EVENTS_URL COMPANY_MCP_SERVICE_TOKEN COMPANY_MCP_TENANT_ID")
                .containsEntry("undelivered", 1L);
    }

    @Test
    void reportsUpWhenFullyConfigured() {
        WikiEventHttpAdapter adapter = new WikiEventHttpAdapter(
                JSON, HttpClient.newHttpClient(), "http://127.0.0.1:9", "test-token-not-real",
                "a1a1a1a1-0000-4000-8000-000000000001");

        Health health = new WikiEventHealthIndicator(adapter).health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("undelivered", 0L);
        assertThat(health.getDetails()).doesNotContainKey("missing");
    }
}
