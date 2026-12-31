package dev.openbrain.setup;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.identity.Role;
import dev.openbrain.identity.UserId;
import dev.openbrain.identity.application.UserView;
import dev.openbrain.identity.application.port.AccountRepository;
import dev.openbrain.identity.domain.Account;
import dev.openbrain.settings.Setting;
import dev.openbrain.settings.application.SettingsService;
import dev.openbrain.settings.application.port.SettingsStore;
import dev.openbrain.platform.ai.OpenBrainGatewayHeaders;
import dev.openbrain.platform.ai.OpenBrainGatewayProperties;
import dev.openbrain.setup.application.ProbeAi;
import dev.openbrain.setup.application.ProbeAi.AiProbeResult;
import dev.openbrain.setup.application.SetupException;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class ProbeAiTest {

    private static final class InMemorySettingsStore implements SettingsStore {
        private final Map<Setting, String> map = new EnumMap<>(Setting.class);

        @Override
        public Map<Setting, String> loadAll() {
            return Map.copyOf(map);
        }

        @Override
        public void upsert(Setting s, String plainValue) {
            map.put(s, plainValue);
        }
    }

    private HttpServer server;
    private String baseUrl;
    private int modelsStatus = 200;
    private int chatStatus = 200;
    private int embedStatus = 200;
    private int embedDims = 1536;
    private ProbeAi probeAi;
    private SettingsService settingsService;
    private @Nullable String lastChatAuth;
    private @Nullable String lastChatDataClass;
    private @Nullable String lastChatTrace;
    private @Nullable String lastChatBody;
    private @Nullable String lastEmbedBody;
    private @Nullable String lastEmbedToken;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/models", ex -> {
            if (modelsStatus != 200) {
                respond(ex, modelsStatus, "{\"error\":\"not found\"}");
                return;
            }
            respond(ex, 200, "{\"data\":[{\"id\":\"gpt-4o-mini\"},{\"id\":\"text-embedding-3-small\"}]}");
        });
        server.createContext("/v1/chat/completions", ex -> {
            lastChatAuth = ex.getRequestHeaders().getFirst("Authorization");
            lastChatDataClass = ex.getRequestHeaders().getFirst("X-SDLC-Data-Class");
            lastChatTrace = ex.getRequestHeaders().getFirst("traceparent");
            lastChatBody = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (chatStatus != 200) {
                respond(ex, chatStatus, "{\"error\":{\"message\":\"invalid key secret-key-123\"}}");
                return;
            }
            respond(ex, 200, "{\"choices\":[{\"message\":{\"content\":\"OK\"}}]}");
        });
        server.createContext("/v1/embeddings", ex -> {
            lastEmbedToken = ex.getRequestHeaders().getFirst("X-Company-Mcp-Token");
            lastEmbedBody = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (embedStatus != 200) {
                respond(ex, embedStatus, "{\"error\":\"failed\"}");
                return;
            }
            String vector = IntStream.range(0, embedDims)
                    .mapToObj(i -> "0.01")
                    .collect(Collectors.joining(",", "[", "]"));
            respond(ex, 200, "{\"data\":[{\"embedding\":" + vector + "}]}");
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";

        InMemorySettingsStore store = new InMemorySettingsStore();
        settingsService = new SettingsService(store, Map::of, e -> {});
        CatalogHolder holder = new CatalogHolder(Optional::empty, e -> {});
        SetupState setupState = new SetupState(settingsService, stubAccountRepo(), holder, true);
        SetupCode setupCode = new SetupCode();
        probeAi = new ProbeAi(JsonMapper.builder().build(), settingsService, setupState, setupCode);
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void detects1536DimensionsAndSavesAllFiveAiSettings() {
        AiProbeResult res = probeAi.verifyAndSave(baseUrl, "sk-secret-key", "gpt-4o-mini", "text-embedding-3-small");

        assertThat(res.chatOk()).isTrue();
        assertThat(res.embeddingOk()).isTrue();
        assertThat(res.embeddingDimensions()).isEqualTo(1536);
        assertThat(res.error()).isNull();

        assertThat(settingsService.value(Setting.AI_BASE_URL)).contains(baseUrl);
        assertThat(settingsService.value(Setting.AI_API_KEY)).contains("sk-secret-key");
        assertThat(settingsService.value(Setting.AI_CHAT_MODEL)).contains("gpt-4o-mini");
        assertThat(settingsService.value(Setting.AI_EMBEDDING_MODEL)).contains("text-embedding-3-small");
        assertThat(settingsService.value(Setting.AI_EMBEDDING_DIMENSIONS)).contains("1536");
    }

    @Test
    void gatewayProbeSendsAliasDataClassAndDropsProviderKey() {
        var properties = new OpenBrainGatewayProperties();
        properties.setToken("service-token");
        properties.setTenantId("a1a1a1a1-0000-4000-8000-000000000001");
        CatalogHolder holder = new CatalogHolder(Optional::empty, e -> {});
        ProbeAi gatewayProbe = new ProbeAi(
                JsonMapper.builder().build(),
                settingsService,
                new SetupState(settingsService, stubAccountRepo(), holder, true),
                new SetupCode(),
                new OpenBrainGatewayHeaders(properties));

        AiProbeResult res = gatewayProbe.probe(
                baseUrl, "sk-secret-key", "google/gemini-2.0-flash-001", "text-embedding-3-small");

        assertThat(res.chatOk()).isTrue();
        assertThat(res.embeddingOk()).isTrue();
        assertThat(lastChatAuth).isNull();
        assertThat(lastChatDataClass).isEqualTo("vertraulich");
        assertThat(lastChatTrace).matches("00-[0-9a-f]{32}-[0-9a-f]{16}-01");
        assertThat(lastChatBody).contains("\"model\":\"standard\"").doesNotContain("gemini");
        assertThat(lastEmbedBody).contains("\"model\":\"embedding\"");
        assertThat(lastEmbedToken).isEqualTo("service-token");
    }

    @Test
    void modelsEndpoint404ReturnsEmptyList() {
        modelsStatus = 404;

        List<String> models = probeAi.models(baseUrl, "sk-secret-key");
        assertThat(models).isEmpty();
    }

    @Test
    void rejectedKeyReturnsSchluesselAbgelehntWithoutLeakingKey() {
        chatStatus = 401;

        AiProbeResult res = probeAi.probe(baseUrl, "secret-key-123", "gpt-4o-mini", "text-embedding-3-small");
        assertThat(res.chatOk()).isFalse();
        assertThat(res.embeddingOk()).isFalse();
        assertThat(res.error()).isEqualTo("Schlüssel abgelehnt");
        assertThat(res.error()).doesNotContain("secret-key-123");

        assertThatThrownBy(() ->
                        probeAi.verifyAndSave(baseUrl, "secret-key-123", "gpt-4o-mini", "text-embedding-3-small"))
                .isInstanceOf(SetupException.class)
                .satisfies(e -> {
                    SetupException se = (SetupException) e;
                    assertThat(se.code()).isEqualTo(SetupException.Code.AI_PROBE_FAILED);
                    assertThat(se.detail()).isEqualTo("Schlüssel abgelehnt");
                    assertThat(se.detail()).doesNotContain("secret-key-123");
                });
    }

    private static AccountRepository stubAccountRepo() {
        return new AccountRepository() {
            @Override
            public Optional<Account> findByEmail(String email) {
                return Optional.empty();
            }

            @Override
            public Optional<Account> findById(UserId id) {
                return Optional.empty();
            }

            @Override
            public Optional<Account> lockById(UserId id) {
                return Optional.empty();
            }

            @Override
            public List<UserId> lockActiveAdmins() {
                return List.of(new UserId(1L));
            }

            @Override
            public Optional<UserId> insertInvited(String email, String name, Role role, Instant now) {
                return Optional.empty();
            }

            @Override
            public void saveSignInState(UserId id, int failedAttempts, @Nullable Instant lockedUntil) {}

            @Override
            public void setPassword(UserId id, String passwordHash, Instant now) {}

            @Override
            public void setStatus(UserId id, Account.Status status, Instant now) {}

            @Override
            public void setGitLabUsername(UserId id, @Nullable String username, Instant now) {}

            @Override
            public List<UserView> page(int offset, int limit) {
                return List.of();
            }

            @Override
            public long count() {
                return 1;
            }

            @Override
            public void insertLink(UserId user, String tokenHash, LinkPurpose purpose, Instant expiresAt, Instant now) {}

            @Override
            public boolean isLinkLive(String tokenHash, Instant now) {
                return false;
            }

            @Override
            public Optional<ConsumedLink> consumeLink(String tokenHash, Instant now) {
                return Optional.empty();
            }

            @Override
            public void voidLinks(UserId user, Instant now) {}

            @Override
            public void endSessions(UserId user) {}

            @Override
            public void endSessionsExcept(UserId user, String keptSessionId) {}
        };
    }

    private static void respond(HttpExchange ex, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
