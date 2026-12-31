package dev.openbrain.identity.adapter.out;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import dev.openbrain.identity.application.port.PatGateway.Failure;
import dev.openbrain.identity.application.port.PatGateway.GitLabCallFailed;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** The overall time limit covers the whole answer, a body that trickles in included. */
class GitLabHttpGatewayTest {

    private final WireMockServer gitlab = new WireMockServer(wireMockConfig().dynamicPort());

    @BeforeEach
    void start() {
        gitlab.start();
    }

    @AfterEach
    void stop() {
        gitlab.stop();
    }

    @Test
    void slowBodyHitsTheOverallTimeLimit() {
        gitlab.stubFor(get("/api/v4/user").willReturn(aResponse()
                .withStatus(200)
                .withBody("{\"id\":42,\"username\":\"mara\",\"name\":\"Mara\",\"email\":\"mara@firma.de\"}")
                .withChunkedDribbleDelay(10, 3000)));
        var gateway = new GitLabHttpGateway(gitlab.baseUrl(), JsonMapper.builder().build(), Duration.ofMillis(500));
        long started = System.nanoTime();
        assertThatThrownBy(() -> gateway.account("glpat-x"))
                .isInstanceOfSatisfying(GitLabCallFailed.class, e -> assertThat(e.failure()).isEqualTo(Failure.UNAVAILABLE))
                .hasMessageNotContaining("glpat-x");
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(2500));
    }
}
