package dev.openbrain.platform.ai;

import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.matching;
import static com.github.tomakehurst.wiremock.client.WireMock.matchingJsonPath;
import static com.github.tomakehurst.wiremock.client.WireMock.ok;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.options;
import static org.assertj.core.api.Assertions.assertThat;

import com.github.tomakehurst.wiremock.WireMockServer;
import dev.openbrain.catalog.AiSettings;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

/** Outgoing model calls carry the SDLC headers and, in gateway mode, the alias instead of a provider key. */
class OpenBrainGatewayHeadersTest {

    private static final String TENANT = "a1a1a1a1-0000-4000-8000-000000000001";
    private static final String TRACEPARENT = "00-[0-9a-f]{32}-[0-9a-f]{16}-01";
    private static final String CHAT_BODY = """
            {"id":"1","object":"chat.completion","created":1,"model":"standard","choices":[{"index":0,
            "message":{"role":"assistant","content":"{\\"value\\":\\"ok\\"}"},"finish_reason":"stop"}]}
            """;
    private static final String EMBEDDING_BODY = """
            {"object":"list","data":[{"object":"embedding","index":0,"embedding":[0.1,0.2]}],"model":"embedding","usage":{"prompt_tokens":1,"total_tokens":1}}
            """;

    private WireMockServer server;

    @BeforeEach
    void start() {
        server = new WireMockServer(options().dynamicPort());
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop();
    }

    @Test
    void gatewayChatSendsDataClassTraceparentAndAlias() {
        server.stubFor(post(urlEqualTo("/v1/chat/completions")).willReturn(okJson(CHAT_BODY)));
        var chat = new SpringAiChatGateway(settings("google/gemini-2.0-flash-001", "text-embedding-3-small"),
                new PromptLibrary(), headers());

        assertThat(chat.structured(new PromptRef("answer", "Return JSON"), Map.of(), Answer.class).value())
                .isEqualTo("ok");

        server.verify(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withHeader(OpenBrainGatewayHeaders.HEADER_DATA_CLASS, equalTo("vertraulich"))
                .withHeader(OpenBrainGatewayHeaders.HEADER_SOURCE, equalTo("company-brain"))
                .withHeader(OpenBrainGatewayHeaders.HEADER_TOKEN, equalTo("service-token"))
                .withHeader(OpenBrainGatewayHeaders.HEADER_TENANT, equalTo(TENANT))
                .withHeader(OpenBrainGatewayHeaders.HEADER_TRACEPARENT, matching(TRACEPARENT))
                .withoutHeader("Authorization")
                .withRequestBody(matchingJsonPath("$.model", equalTo("standard"))));
    }

    @Test
    void gatewayEmbeddingUsesEmbeddingAlias() {
        server.stubFor(post(urlEqualTo("/v1/embeddings")).willReturn(okJson(EMBEDDING_BODY)));
        var gateway = new SpringAiEmbeddingGateway(
                settings("chat-test", "text-embedding-3-small"), headers());

        assertThat(gateway.embed(List.of("x"))).hasSize(1);

        server.verify(postRequestedFor(urlEqualTo("/v1/embeddings"))
                .withHeader(OpenBrainGatewayHeaders.HEADER_DATA_CLASS, equalTo("vertraulich"))
                .withHeader(OpenBrainGatewayHeaders.HEADER_TRACEPARENT, matching(TRACEPARENT))
                .withoutHeader("Authorization")
                .withRequestBody(matchingJsonPath("$.model", equalTo("embedding"))));
    }

    @Test
    void restClientCustomizerCarriesDataClassAndTraceparent() {
        server.stubFor(get(urlEqualTo("/ping")).willReturn(ok("pong")));
        var builder = RestClient.builder().baseUrl("http://localhost:" + server.port());
        headers().restClientCustomizer().customize(builder);

        assertThat(builder.build().get().uri("/ping").retrieve().body(String.class)).isEqualTo("pong");

        server.verify(getRequestedFor(urlEqualTo("/ping"))
                .withHeader(OpenBrainGatewayHeaders.HEADER_DATA_CLASS, equalTo("vertraulich"))
                .withHeader(OpenBrainGatewayHeaders.HEADER_SOURCE, equalTo("company-brain"))
                .withHeader(OpenBrainGatewayHeaders.HEADER_TOKEN, equalTo("service-token"))
                .withHeader(OpenBrainGatewayHeaders.HEADER_TENANT, equalTo(TENANT))
                .withHeader(OpenBrainGatewayHeaders.HEADER_TRACEPARENT, matching(TRACEPARENT)));
    }

    private AiSettings settings(String chatModel, String embeddingModel) {
        return new AiSettings("http://localhost:" + server.port() + "/v1", "provider-key",
                chatModel, embeddingModel, 2, 5);
    }

    private static OpenBrainGatewayHeaders headers() {
        var properties = new OpenBrainGatewayProperties();
        properties.setToken("service-token");
        properties.setTenantId(TENANT);
        properties.setAlias("standard");
        properties.setDataClass("vertraulich");
        return new OpenBrainGatewayHeaders(properties);
    }

    record Answer(String value) {}
}
