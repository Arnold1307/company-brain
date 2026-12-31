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

    /** The provider answers, but only after the configured timeout has passed: the call must give up first. */
    @Test void embeddingTimeoutBecomesAiUnavailable() {
        server.stubFor(post(urlEqualTo("/v1/embeddings")).willReturn(okJson(EMBEDDING_BODY)
                .withFixedDelay(3_000)));
        var gateway = new SpringAiEmbeddingGateway(settings(Duration.ofSeconds(120), Duration.ofSeconds(1)));
        long started = System.nanoTime();
        assertThatThrownBy(() -> gateway.embed(List.of("x"))).isInstanceOf(AiUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
    }

    @Test void chatTimeoutBecomesAiUnavailable() {
        server.stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(okJson(CHAT_BODY)
                .withFixedDelay(3_000)));
        var chat = new SpringAiChatGateway(settings(Duration.ofSeconds(1), Duration.ofSeconds(60)), new PromptLibrary());
        long started = System.nanoTime();
        assertThatThrownBy(() -> chat.structured(new PromptRef("answer", "Return JSON"), Map.of(), Answer.class))
                .isInstanceOf(AiUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(3));
    }

    @Test void defaultTimeoutsAreTwoMinutesForChatAndOneMinuteForEmbeddings() {
        var defaults = new AiSettings("https://llm.example.com/v1", "k", "chat", "embed", 2, 5);
        assertThat(defaults.chatTimeout()).isEqualTo(Duration.ofMinutes(2));
        assertThat(defaults.embeddingTimeout()).isEqualTo(Duration.ofSeconds(60));
    }

    @Test void invalidJsonBecomesAiUnavailable() {
        server.stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(okJson("kein json")));
        var chat = new SpringAiChatGateway(settings(), new PromptLibrary());
        assertThatThrownBy(() -> chat.structured(new PromptRef("answer", "Return JSON"), Map.of(), Answer.class))
                .isInstanceOf(AiUnavailableException.class);
    }

    @Test void invalidModelJsonIsInvalidOutputNotAnOutage() {
        server.stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(okJson("""
                {"id":"1","object":"chat.completion","created":1,"model":"chat-test","choices":[{"index":0,
                "message":{"role":"assistant","content":"kein json"},"finish_reason":"stop"}]}
                """)));
        var chat = new SpringAiChatGateway(settings(), new PromptLibrary());
        assertThatThrownBy(() -> chat.structured(new PromptRef("answer", "Return JSON"), Map.of(), Answer.class))
                .isInstanceOf(AiInvalidOutputException.class)
                .hasMessageNotContaining("kein json");
    }

    @Test void dataBelowMarkerIsSentAsUserMessage() {
        server.stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(okJson("""
                {"id":"1","object":"chat.completion","created":1,"model":"chat-test","choices":[{"index":0,
                "message":{"role":"assistant","content":"{\\"value\\":\\"ok\\"}"},"finish_reason":"stop"}]}
                """)));
        var chat = new SpringAiChatGateway(settings(), new PromptLibrary());
        var prompt = new PromptRef("split", "Rules only.\n" + PromptLibrary.USER_DATA_MARKER + "\n<data>{{data}}</data>");
        assertThat(chat.structured(prompt, Map.of("data", "untrusted"), Answer.class).value()).isEqualTo("ok");
        server.verify(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withRequestBody(matchingJsonPath("$.messages[0].role", equalTo("system")))
                .withRequestBody(matchingJsonPath("$.messages[0].content", notContaining("untrusted")))
                .withRequestBody(matchingJsonPath("$.messages[1].role", equalTo("user")))
                .withRequestBody(matchingJsonPath("$.messages[1].content", containing("<data>untrusted</data>"))));
    }

    @Test void errorMessageDoesNotContainKey() {
        server.stubFor(post(urlEqualTo("/v1/embeddings")).willReturn(serverError()));
        var gateway = new SpringAiEmbeddingGateway(settings());
        assertThatThrownBy(() -> gateway.embed(List.of("x"))).isInstanceOf(AiUnavailableException.class)
                .hasMessageNotContaining("k");
    }

    private static final String EMBEDDING_BODY = """
            {"object":"list","data":[{"object":"embedding","index":0,"embedding":[0.1,0.2]}],"model":"test","usage":{"prompt_tokens":1,"total_tokens":1}}
            """;

    private static final String CHAT_BODY = """
            {"id":"1","object":"chat.completion","created":1,"model":"chat-test","choices":[{"index":0,
            "message":{"role":"assistant","content":"{\\"value\\":\\"ok\\"}"},"finish_reason":"stop"}]}
            """;

    private AiSettings settings() {
        return settings(AiSettings.DEFAULT_CHAT_TIMEOUT, AiSettings.DEFAULT_EMBEDDING_TIMEOUT);
    }

    private AiSettings settings(Duration chatTimeout, Duration embeddingTimeout) {
        return new AiSettings("http://localhost:" + server.port() + "/v1", "k", "chat-test", "embed-test", 2, 5,
                chatTimeout, embeddingTimeout);
    }

    record Answer(String value) {}
}
