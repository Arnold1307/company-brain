package dev.openbrain.wiki.adapter.out;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import dev.openbrain.PostgresTestBase;
import dev.openbrain.wiki.domain.WikiRefRules;
import java.net.http.HttpClient;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.json.JsonMapper;

/** WS-25 T4: transaktionale Outbox für wiki.updated gegen echtes PostgreSQL. */
@Testcontainers(disabledWithoutDocker = true)
class WikiEventOutboxIT extends PostgresTestBase {

    private static final String TENANT = "a1a1a1a1-0000-4000-8000-000000000001";

    @Autowired JdbcClient db;
    @Autowired JsonMapper json;
    @Autowired PlatformTransactionManager txManager;

    private WireMockServer server;
    private WikiEventOutbox outbox;

    @BeforeEach
    void setUp() {
        // The relay claims every due row, so rows left by other test classes would interfere.
        db.sql("delete from wiki_event_outbox").update();
        server = new WireMockServer(WireMockConfiguration.wireMockConfig().dynamicPort());
        server.start();
        outbox = new WikiEventOutbox(db, json, txManager, new WikiEventHttpAdapter(
                HttpClient.newHttpClient(), server.baseUrl(), "test-token-not-real", TENANT));
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    @Test
    void eventIsRolledBackWithTheCallersTransaction() {
        UUID eventId = UUID.randomUUID();
        TransactionTemplate tt = new TransactionTemplate(txManager);

        tt.executeWithoutResult(status -> {
            outbox.enqueueWikiUpdated(envelope(eventId));
            status.setRollbackOnly();
        });

        assertThat(statusOf(eventId)).isEmpty();
    }

    @Test
    void eventIsCommittedWithTheCallersTransactionAndStaysPendingWhenNotConfigured() {
        UUID eventId = UUID.randomUUID();
        TransactionTemplate tt = new TransactionTemplate(txManager);

        tt.executeWithoutResult(status -> outbox.enqueueWikiUpdated(envelope(eventId)));

        assertThat(statusOf(eventId)).contains("PENDING");
        assertThat(db.sql("select event_type from wiki_event_outbox where event_id = :id")
                .param("id", eventId).query(String.class).single()).isEqualTo("wiki.updated");
    }

    @Test
    void retriesWithTheSameEventIdUntilCompanyMcpAccepts() {
        UUID eventId = UUID.randomUUID();
        outbox.enqueueWikiUpdated(envelope(eventId));
        server.stubFor(post(urlEqualTo("/api/v1/events")).inScenario("retry")
                .whenScenarioStateIs("Started")
                .willReturn(aResponse().withStatus(503))
                .willSetStateTo("Recovered"));
        server.stubFor(post(urlEqualTo("/api/v1/events")).inScenario("retry")
                .whenScenarioStateIs("Recovered")
                .willReturn(aResponse().withStatus(201)));

        outbox.relayBatch();
        assertThat(statusOf(eventId)).contains("PENDING");
        assertThat(attemptsOf(eventId)).isEqualTo(1);

        db.sql("update wiki_event_outbox set next_attempt_at = now() where event_id = :id")
                .param("id", eventId).update();
        outbox.relayBatch();

        assertThat(statusOf(eventId)).contains("DELIVERED");
        assertThat(attemptsOf(eventId)).isEqualTo(2);
        server.verify(2, postRequestedFor(urlEqualTo("/api/v1/events"))
                .withHeader("X-SDLC-Event-Id", equalTo(eventId.toString()))
                .withHeader("X-Company-Mcp-Token", equalTo("test-token-not-real"))
                .withHeader("X-SDLC-Tenant-Id", equalTo(TENANT)));
    }

    @Test
    void permanentClientErrorRejectsTheEvent() {
        UUID eventId = UUID.randomUUID();
        outbox.enqueueWikiUpdated(envelope(eventId));
        server.stubFor(post(urlEqualTo("/api/v1/events")).willReturn(aResponse().withStatus(400)));

        outbox.relayBatch();

        assertThat(statusOf(eventId)).contains("REJECTED");
        assertThat(outbox.undeliveredCount()).isEqualTo(1L);
    }

    private Optional<String> statusOf(UUID eventId) {
        return db.sql("select status from wiki_event_outbox where event_id = :id")
                .param("id", eventId).query(String.class).optional();
    }

    private int attemptsOf(UUID eventId) {
        return db.sql("select attempts from wiki_event_outbox where event_id = :id")
                .param("id", eventId).query(Integer.class).single();
    }

    private static Map<String, Object> envelope(UUID eventId) {
        return WikiRefRules.buildWikiUpdatedEvent(
                eventId.toString(),
                "e1f0a9b8c7d6e5f4a3b2c1d0e9f8a7b6",
                Instant.parse("2026-11-21T14:00:00Z"),
                "passwd-reset.md",
                "9f2c4a1b",
                new WikiRefRules.SpecRef("SPEC-GP-PASSWD", "1", "sha256:" + "c".repeat(64)));
    }
}
