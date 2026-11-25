package dev.openbrain.setup.application;

import dev.openbrain.platform.ai.OpenBrainGatewayHeaders;
import dev.openbrain.settings.Setting;
import dev.openbrain.settings.SettingSource;
import dev.openbrain.settings.application.SettingsService;
import dev.openbrain.setup.SetupCode;
import dev.openbrain.setup.SetupState;
import dev.openbrain.setup.application.SetupException.Code;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Probes an OpenAI-compatible AI endpoint (chat + embeddings), measures embedding vector dimensions, lists available
 * models if supported, and persists AI settings without exposing the API key or response body on failure.
 */
public class ProbeAi {

    static final Duration TIMEOUT = Duration.ofSeconds(20);

    public record AiProbeResult(
            boolean chatOk, boolean embeddingOk, int embeddingDimensions, @Nullable String error) {}

    private final JsonMapper json;
    private final SettingsService settings;
    private final SetupState setupState;
    private final SetupCode setupCode;
    private final Duration timeout;
    private final HttpClient http;
    private final @Nullable OpenBrainGatewayHeaders gatewayHeaders;

    public ProbeAi(
            JsonMapper json,
            SettingsService settings,
            SetupState setupState,
            SetupCode setupCode) {
        this(json, settings, setupState, setupCode, TIMEOUT, null);
    }

    public ProbeAi(
            JsonMapper json,
            SettingsService settings,
            SetupState setupState,
            SetupCode setupCode,
            OpenBrainGatewayHeaders gatewayHeaders) {
        this(json, settings, setupState, setupCode, TIMEOUT, gatewayHeaders);
    }

    public ProbeAi(
            JsonMapper json,
            SettingsService settings,
            SetupState setupState,
            SetupCode setupCode,
            Duration timeout) {
        this(json, settings, setupState, setupCode, timeout, null);
    }

    public ProbeAi(
            JsonMapper json,
            SettingsService settings,
            SetupState setupState,
            SetupCode setupCode,
            Duration timeout,
            @Nullable OpenBrainGatewayHeaders gatewayHeaders) {
        this.json = json;
        this.settings = settings;
        this.setupState = setupState;
        this.setupCode = setupCode;
        this.timeout = timeout;
        this.gatewayHeaders = gatewayHeaders;
        this.http = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    public List<String> models(String baseUrl, @Nullable String apiKey) {
        String effectiveUrl = effectiveBaseUrl(baseUrl);
        String effectiveKey = effectiveApiKey(apiKey);
        if (effectiveUrl.isEmpty() || effectiveKey.isEmpty()) {
            return List.of();
        }
        try {
            HttpResponse<String> response = sendGet(stripSlash(effectiveUrl) + "/models", effectiveKey);
            if (response.statusCode() != 200) {
                return List.of();
            }
            JsonNode root = json.readTree(response.body());
            JsonNode data = root.path("data");
            if (!data.isArray()) {
                return List.of();
            }
            List<String> ids = new ArrayList<>();
            for (JsonNode item : data) {
                JsonNode id = item.path("id");
                if (id.isString() && !id.stringValue().isBlank()) {
                    ids.add(id.stringValue());
                }
            }
            return ids.stream().sorted().toList();
        } catch (Exception e) {
            return List.of();
        }
    }

    public AiProbeResult probe(String baseUrl, String apiKey, String chatModel, String embeddingModel) {
        String cleanUrl = stripSlash(baseUrl.strip());
        String cleanKey = apiKey.strip();
        String cleanChat = chatModel.strip();
        String cleanEmbedding = embeddingModel.strip();
        if (cleanUrl.isEmpty() || cleanKey.isEmpty() || cleanChat.isEmpty() || cleanEmbedding.isEmpty()) {
            return new AiProbeResult(false, false, 0, "Bitte alle KI-Pflichtfelder ausfüllen.");
        }

        // 1. Probe chat completions
        boolean chatOk;
        try {
            String chatBody = json.writeValueAsString(Map.of(
                    "model", outboundChat(cleanChat),
                    "messages", List.of(Map.of("role", "user", "content", "Antworte mit OK")),
                    "max_tokens", 5));
            HttpResponse<String> chatRes = sendPost(cleanUrl + "/chat/completions", cleanKey, chatBody);
            if (chatRes.statusCode() == 401 || chatRes.statusCode() == 403) {
                return new AiProbeResult(false, false, 0, "Schlüssel abgelehnt");
            }
            if (chatRes.statusCode() != 200) {
                return new AiProbeResult(
                        false, false, 0, "Chat-Modell antwortet mit Status " + chatRes.statusCode() + ".");
            }
            JsonNode root = json.readTree(chatRes.body());
            chatOk = root.path("choices").isArray() && !root.path("choices").isEmpty();
            if (!chatOk) {
                return new AiProbeResult(false, false, 0, "Ungültige Antwort vom Chat-Modell.");
            }
        } catch (JacksonException e) {
            return new AiProbeResult(false, false, 0, "Ungültige JSON-Antwort vom KI-Anbieter.");
        } catch (Exception e) {
            return new AiProbeResult(false, false, 0, "KI-Anbieter nicht erreichbar.");
        }

        // 2. Probe embeddings
        try {
            String embedBody = json.writeValueAsString(Map.of(
                    "model", outboundEmbedding(cleanEmbedding),
                    "input", "test"));
            HttpResponse<String> embedRes = sendPost(cleanUrl + "/embeddings", cleanKey, embedBody);
            if (embedRes.statusCode() == 401 || embedRes.statusCode() == 403) {
                return new AiProbeResult(true, false, 0, "Schlüssel abgelehnt");
            }
            if (embedRes.statusCode() != 200) {
                return new AiProbeResult(
                        true, false, 0, "Embedding-Modell antwortet mit Status " + embedRes.statusCode() + ".");
            }
            JsonNode root = json.readTree(embedRes.body());
            JsonNode vec = root.path("data").path(0).path("embedding");
            if (!vec.isArray() || vec.isEmpty()) {
                return new AiProbeResult(true, false, 0, "Embedding-Antwort enthält keinen Vektor.");
            }
            return new AiProbeResult(true, true, vec.size(), null);
        } catch (JacksonException e) {
            return new AiProbeResult(true, false, 0, "Ungültige Embedding-Antwort vom KI-Anbieter.");
        } catch (Exception e) {
            return new AiProbeResult(true, false, 0, "Embedding-Endpunkt nicht erreichbar.");
        }
    }

    public AiProbeResult verifyAndSave(
            @Nullable String baseUrlInput,
            @Nullable String apiKeyInput,
            @Nullable String chatModelInput,
            @Nullable String embeddingModelInput) {
        String effectiveUrl = effectiveBaseUrl(baseUrlInput);
        String effectiveKey = effectiveApiKey(apiKeyInput);
        String effectiveChat = (chatModelInput == null || chatModelInput.isBlank())
                ? settings.value(Setting.AI_CHAT_MODEL).orElse("")
                : chatModelInput.strip();
        String effectiveEmbed = (embeddingModelInput == null || embeddingModelInput.isBlank())
                ? settings.value(Setting.AI_EMBEDDING_MODEL).orElse("")
                : embeddingModelInput.strip();

        AiProbeResult res = probe(effectiveUrl, effectiveKey, effectiveChat, effectiveEmbed);
        if (!res.chatOk() || !res.embeddingOk()) {
            throw new SetupException(
                    Code.AI_PROBE_FAILED,
                    res.error() == null ? "KI-Prüfung fehlgeschlagen." : res.error(),
                    Map.of(
                            "chatOk", res.chatOk(),
                            "embeddingOk", res.embeddingOk(),
                            "embeddingDimensions", res.embeddingDimensions()));
        }

        Map<Setting, String> toSave = new EnumMap<>(Setting.class);
        putIfWritable(toSave, Setting.AI_BASE_URL, effectiveUrl);
        putIfWritable(toSave, Setting.AI_API_KEY, effectiveKey);
        putIfWritable(toSave, Setting.AI_CHAT_MODEL, effectiveChat);
        putIfWritable(toSave, Setting.AI_EMBEDDING_MODEL, effectiveEmbed);
        putIfWritable(toSave, Setting.AI_EMBEDDING_DIMENSIONS, Integer.toString(res.embeddingDimensions()));
        if (!toSave.isEmpty()) {
            settings.save(toSave);
        }
        if (!setupState.required()) {
            setupCode.invalidate();
        }
        return res;
    }

    private void putIfWritable(Map<Setting, String> target, Setting setting, String value) {
        if (settings.source(setting).orElse(SettingSource.DEFAULT) != SettingSource.ENV) {
            target.put(setting, value);
        }
    }

    private String effectiveBaseUrl(@Nullable String input) {
        if (input != null && !input.isBlank()) {
            return input.strip();
        }
        return settings.value(Setting.AI_BASE_URL).orElse("");
    }

    private String effectiveApiKey(@Nullable String input) {
        if (input != null && !input.isBlank()) {
            return input.strip();
        }
        return settings.value(Setting.AI_API_KEY).orElse("");
    }

    private static String stripSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private String outboundChat(String model) {
        return gatewayHeaders == null ? model : gatewayHeaders.chatModel(model);
    }

    private String outboundEmbedding(String model) {
        return gatewayHeaders == null ? model : gatewayHeaders.embeddingModel(model);
    }

    private HttpRequest.Builder withCallHeaders(HttpRequest.Builder builder, String apiKey) {
        if (gatewayHeaders == null || !gatewayHeaders.isGateway()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
        if (gatewayHeaders != null) {
            gatewayHeaders.apply(builder);
        }
        return builder;
    }

    private HttpResponse<String> sendGet(String url, String apiKey)
            throws ExecutionException, InterruptedException, TimeoutException {
        HttpRequest req = withCallHeaders(HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .header("Accept", "application/json"), apiKey)
                .GET()
                .build();
        CompletableFuture<HttpResponse<String>> future = http.sendAsync(req, HttpResponse.BodyHandlers.ofString());
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | ExecutionException | InterruptedException e) {
            future.cancel(true);
            throw e;
        }
    }

    private HttpResponse<String> sendPost(String url, String apiKey, String jsonBody)
            throws ExecutionException, InterruptedException, TimeoutException {
        HttpRequest req = withCallHeaders(HttpRequest.newBuilder(URI.create(url))
                .timeout(timeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json"), apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                .build();
        CompletableFuture<HttpResponse<String>> future = http.sendAsync(req, HttpResponse.BodyHandlers.ofString());
        try {
            return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | ExecutionException | InterruptedException e) {
            future.cancel(true);
            throw e;
        }
    }
}
