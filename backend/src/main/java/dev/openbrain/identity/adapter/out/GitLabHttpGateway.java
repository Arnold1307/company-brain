package dev.openbrain.identity.adapter.out;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.identity.application.port.PatGateway;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * GitLab REST API v4 with the person's PAT in the {@code PRIVATE-TOKEN} header. 10 s time limit per call, redirects
 * are not followed (the header must not travel to another host). Nothing about the request or response is logged, and
 * no failure carries the token, the URL or the body.
 */
@Component
class GitLabHttpGateway implements PatGateway {

    static final Duration TIMEOUT = Duration.ofSeconds(10);

    private final @Nullable CatalogHolder catalogHolder;
    private final @Nullable String fixedApiBase;
    private final JsonMapper json;
    private final Duration timeout;
    private final HttpClient http;

    @Autowired
    GitLabHttpGateway(CatalogHolder catalogHolder, JsonMapper json) {
        this.catalogHolder = catalogHolder;
        this.fixedApiBase = null;
        this.json = json;
        this.timeout = TIMEOUT;
        this.http = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    GitLabHttpGateway(String baseUrl, JsonMapper json, Duration timeout) {
        this.catalogHolder = null;
        this.fixedApiBase = stripSlash(baseUrl) + "/api/v4";
        this.json = json;
        this.timeout = timeout;
        this.http = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    private static String stripSlash(String baseUrl) {
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    private String apiBase() {
        if (catalogHolder != null) {
            return stripSlash(catalogHolder.require().gitlab().baseUrl()) + "/api/v4";
        }
        if (fixedApiBase != null) {
            return fixedApiBase;
        }
        throw new IllegalStateException("GitLab base URL is not configured");
    }

    @Override
    public GitLabAccount account(String pat) {
        HttpResponse<String> response = get("/user", pat);
        if (response.statusCode() != 200) {
            throw new GitLabCallFailed(failureOf(response));
        }
        JsonNode user = parse(response.body());
        JsonNode id = user.path("id");
        String username = text(user, "username");
        if (!id.isIntegralNumber() || username == null) {
            throw new GitLabCallFailed(Failure.UNAVAILABLE);
        }
        String name = text(user, "name");
        return new GitLabAccount(id.asLong(), username, name == null ? username : name, text(user, "email"));
    }

    @Override
    public Optional<TokenInfo> tokenInfo(String pat) {
        HttpResponse<String> response = get("/personal_access_tokens/self", pat);
        if (response.statusCode() == 403) {
            return Optional.empty();
        }
        if (response.statusCode() != 200) {
            throw new GitLabCallFailed(failureOf(response));
        }
        JsonNode token = parse(response.body());
        Set<String> scopes = new HashSet<>();
        for (JsonNode scope : token.path("scopes")) {
            if (scope.isString()) {
                scopes.add(scope.stringValue());
            }
        }
        boolean active = token.path("active").asBoolean(true) && !token.path("revoked").asBoolean(false);
        return Optional.of(new TokenInfo(date(text(token, "expires_at")), scopes, active));
    }

    @Override
    public boolean canReadRepository(String pat, String projectPath) {
        String project = URLEncoder.encode(projectPath, StandardCharsets.UTF_8).replace("+", "%20");
        HttpResponse<String> response = get("/projects/" + project + "/repository/tree?per_page=1", pat);
        return switch (response.statusCode()) {
            case 200 -> true;
            case 403, 404 -> false;
            default -> throw new GitLabCallFailed(failureOf(response));
        };
    }

    private HttpResponse<String> get(String path, String pat) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(apiBase() + path))
                .timeout(timeout)
                .header("PRIVATE-TOKEN", pat)
                .header("Accept", "application/json")
                .GET()
                .build();
        // The request timeout ends at the response headers; the overall limit also covers a body that trickles in.
        CompletableFuture<HttpResponse<String>> answer = http.sendAsync(request, HttpResponse.BodyHandlers.ofString());
        try {
            return answer.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException | ExecutionException e) {
            answer.cancel(true);
            throw new GitLabCallFailed(Failure.UNAVAILABLE);
        } catch (InterruptedException e) {
            answer.cancel(true);
            Thread.currentThread().interrupt();
            throw new GitLabCallFailed(Failure.UNAVAILABLE);
        }
    }

    /** 401 means the token is not accepted; GitLab says in the body when it has expired. */
    private Failure failureOf(HttpResponse<String> response) {
        return switch (response.statusCode()) {
            case 401 -> saysExpired(response.body()) ? Failure.EXPIRED : Failure.INVALID;
            case 403 -> Failure.FORBIDDEN;
            default -> Failure.UNAVAILABLE;
        };
    }

    private boolean saysExpired(String body) {
        try {
            String description = text(json.readTree(body), "error_description");
            return description != null && description.toLowerCase(Locale.ROOT).contains("expired");
        } catch (JacksonException e) {
            return false;
        }
    }

    private JsonNode parse(String body) {
        try {
            return json.readTree(body);
        } catch (JacksonException e) {
            throw new GitLabCallFailed(Failure.UNAVAILABLE);
        }
    }

    private static @Nullable String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isString() ? value.stringValue() : null;
    }

    private static @Nullable LocalDate date(@Nullable String value) {
        if (value == null) {
            return null;
        }
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new GitLabCallFailed(Failure.UNAVAILABLE);
        }
    }
}
