package dev.openbrain.platform.ai;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.tomakehurst.wiremock.WireMockServer;
import dev.openbrain.catalog.AiSettings;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;

class SpringAiGatewaysIT {
    private WireMockServer server;

    @BeforeEach void start() { server = new WireMockServer(options().dynamicPort()); server.start(); }
    @AfterEach void stop() { server.stop(); }

    @Test void usesConfiguredBaseUrlAndKey() {
        server.stubFor(post(urlEqualTo("/v1/embeddings")).willReturn(okJson("""
                {"object":"list","data":[{"object":"embedding","index":0,"embedding":[0.1,0.2]}],"model":"test","usage":{"prompt_tokens":1,"total_tokens":1}}
                """)));
        var gateway = new SpringAiEmbeddingGateway(settings());
        assertThat(gateway.embed(List.of("x"))).hasSize(1);
        server.verify(postRequestedFor(urlEqualTo("/v1/embeddings")).withHeader("Authorization", equalTo("Bearer k")));
    }

    @Test void timeoutBecomesAiUnavailable() {
        server.stubFor(post(urlEqualTo("/v1/embeddings")).willReturn(okJson("{}")
                .withFixedDelay(500)));
        var gateway = new SpringAiEmbeddingGateway(settings());
        assertThatThrownBy(() -> gateway.embed(List.of("x"))).isInstanceOf(AiUnavailableException.class);
    }

    @Test void invalidJsonBecomesAiUnavailable() {
        server.stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(okJson("kein json")));
        var chat = new SpringAiChatGateway(settings(), new PromptLibrary());
        assertThatThrownBy(() -> chat.structured(new PromptRef("answer", "Return JSON"), Map.of(), Answer.class))
                .isInstanceOf(AiUnavailableException.class);
    }

    @Test void errorMessageDoesNotContainKey() {
        server.stubFor(post(urlEqualTo("/v1/embeddings")).willReturn(serverError()));
        var gateway = new SpringAiEmbeddingGateway(settings());
        assertThatThrownBy(() -> gateway.embed(List.of("x"))).isInstanceOf(AiUnavailableException.class)
                .hasMessageNotContaining("k");
    }

    private AiSettings settings() {
        return new AiSettings("http://localhost:" + server.port() + "/v1", "k", "chat-test", "embed-test", 2, 5);
    }

    record Answer(String value) {}
}
