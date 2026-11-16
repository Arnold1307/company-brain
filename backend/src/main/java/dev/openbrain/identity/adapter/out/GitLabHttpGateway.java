package dev.openbrain.identity.adapter.out;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.identity.application.port.PatGateway;
import dev.openbrain.settings.Setting;
import dev.openbrain.settings.Settings;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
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
    private static final List<String> LIVE_BRANCH_CANDIDATES = List.of("prod", "production", "live", "release");

    private final @Nullable CatalogHolder catalogHolder;
    private final @Nullable Settings settings;
    private final @Nullable String fixedApiBase;
    private final JsonMapper json;
    private final Duration timeout;
    private final HttpClient http;

    @Autowired
    GitLabHttpGateway(CatalogHolder catalogHolder, ObjectProvider<Settings> settings, JsonMapper json) {
        this.catalogHolder = catalogHolder;
        this.settings = settings.getIfAvailable();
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
        this.settings = null;
        this.fixedApiBase = apiBaseOf(baseUrl);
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

    private static String apiBaseOf(String baseUrl) {
        return stripSlash(baseUrl) + "/api/v4";
    }

    private String apiBase() {
        if (catalogHolder != null && catalogHolder.current().isPresent()) {
            return apiBaseOf(catalogHolder.current().get().gitlab().baseUrl());
        }
        if (settings != null) {
            Optional<String> fromSettings = settings.value(Setting.GITLAB_URL);
            if (fromSettings.isPresent()) {
                return apiBaseOf(fromSettings.get());
            }
        }
        if (catalogHolder != null) {
            return apiBaseOf(catalogHolder.require().gitlab().baseUrl());
        }
        if (fixedApiBase != null) {
            return fixedApiBase;
        }
        throw new IllegalStateException("GitLab base URL is not configured");
    }

    @Override
    public GitLabAccount account(String pat) {
        return accountAt(apiBase(), pat);
    }

    @Override
    public GitLabAccount account(String baseUrl, String pat) {
        return accountAt(apiBaseOf(baseUrl), pat);
    }

    private GitLabAccount accountAt(String apiBase, String pat) {
        HttpResponse<String> response = get(apiBase, "/user", pat);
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
        return tokenInfoAt(apiBase(), pat);
    }

    @Override
    public Optional<TokenInfo> tokenInfo(String baseUrl, String pat) {
        return tokenInfoAt(apiBaseOf(baseUrl), pat);
    }

    private Optional<TokenInfo> tokenInfoAt(String apiBase, String pat) {
        HttpResponse<String> response = get(apiBase, "/personal_access_tokens/self", pat);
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
        HttpResponse<String> response = get(apiBase(), "/projects/" + project + "/repository/tree?per_page=1", pat);
        return switch (response.statusCode()) {
            case 200 -> true;
            case 403, 404 -> false;
            default -> throw new GitLabCallFailed(failureOf(response));
        };
    }

    @Override
    public ProjectPage projects(String baseUrl, String pat, String search, int page) {
        String apiBase = apiBaseOf(baseUrl);
        int safePage = Math.max(1, page);
        String encodedSearch =
                URLEncoder.encode(search == null ? "" : search.strip(), StandardCharsets.UTF_8).replace("+", "%20");
        String query = "/projects?membership=true&min_access_level=20&simple=true&per_page=50&page="
                + safePage
                + "&search="
                + encodedSearch;
        HttpResponse<String> response = get(apiBase, query, pat);
        if (response.statusCode() != 200) {
            throw new GitLabCallFailed(failureOf(response));
        }
        JsonNode root = parse(response.body());
        if (!root.isArray()) {
            throw new GitLabCallFailed(Failure.UNAVAILABLE);
        }
        List<GitLabProject> items = new ArrayList<>();
        for (JsonNode node : root) {
            JsonNode idNode = node.path("id");
            String pathWithNamespace = text(node, "path_with_namespace");
            if (!idNode.isIntegralNumber() || pathWithNamespace == null) {
                continue;
            }
            long id = idNode.asLong();
            String name = text(node, "name");
            String defaultBranch = text(node, "default_branch");
            List<String> branches = fetchCandidateBranches(apiBase, pat, id, defaultBranch);
            items.add(new GitLabProject(
                    id,
                    pathWithNamespace,
                    name == null ? pathWithNamespace : name,
                    defaultBranch == null || defaultBranch.isBlank() ? "main" : defaultBranch,
                    branches));
        }
        String nextPage = response.headers().firstValue("X-Next-Page").orElse("");
        boolean hasMore = !nextPage.isBlank();
        return new ProjectPage(items, hasMore);
    }

    private List<String> fetchCandidateBranches(
            String apiBase, String pat, long projectId, @Nullable String defaultBranch) {
        HttpResponse<String> response = get(apiBase, "/projects/" + projectId + "/repository/branches?per_page=100", pat);
        if (response.statusCode() != 200) {
            return defaultBranch == null ? List.of("main") : List.of(defaultBranch);
        }
        try {
            JsonNode root = json.readTree(response.body());
            if (!root.isArray()) {
                return defaultBranch == null ? List.of("main") : List.of(defaultBranch);
            }
            List<String> names = new ArrayList<>();
            for (JsonNode b : root) {
                String branchName = text(b, "name");
                if (branchName != null && !branchName.isBlank()) {
                    names.add(branchName);
                }
            }
            return names;
        } catch (JacksonException e) {
            return defaultBranch == null ? List.of("main") : List.of(defaultBranch);
        }
    }

    private HttpResponse<String> get(String apiBase, String path, String pat) {
        URI uri;
        try {
            uri = URI.create(apiBase + path);
        } catch (IllegalArgumentException e) {
            throw new GitLabCallFailed(Failure.UNAVAILABLE);
        }
        HttpRequest request = HttpRequest.newBuilder(uri)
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
