package dev.openbrain.wiki.adapter.out;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.net.http.HttpClient;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

/** WS-25 T8 / AK-4: sdlcEvents ist DOWN mit den fehlenden Einstellungsnamen, solange company-mcp nicht konfiguriert ist. */
class WikiEventHealthIndicatorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void reportsDownWithMissingSettingNamesAndZeroUndelivered() {
        WikiEventOutbox outbox = outbox(new WikiEventHttpAdapter(HttpClient.newHttpClient(), "", "", ""));

        Health health = new WikiEventHealthIndicator(outbox).health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails())
                .containsEntry("missing", "COMPANY_MCP_EVENTS_URL COMPANY_MCP_SERVICE_TOKEN COMPANY_MCP_TENANT_ID")
                .containsEntry("undelivered", 0L);
    }

    @Test
    void reportsUpWhenFullyConfigured() {
        WikiEventOutbox outbox = outbox(new WikiEventHttpAdapter(
                HttpClient.newHttpClient(), "http://127.0.0.1:9", "test-token-not-real",
                "a1a1a1a1-0000-4000-8000-000000000001"));

        Health health = new WikiEventHealthIndicator(outbox).health();

        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("undelivered", 0L);
        assertThat(health.getDetails()).doesNotContainKey("missing");
    }

    /** Nur die Konfigurationsabfragen werden hier genutzt; die Datenbank-Kollaborateure sind Mocks. */
    private static WikiEventOutbox outbox(WikiEventHttpAdapter http) {
        return new WikiEventOutbox(
                mock(JdbcClient.class), JSON, mock(PlatformTransactionManager.class), http);
    }
}
