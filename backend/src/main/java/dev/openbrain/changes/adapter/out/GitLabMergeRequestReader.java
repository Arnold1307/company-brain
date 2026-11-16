package dev.openbrain.changes.adapter.out;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.GitLabSettings;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.changes.application.port.OpenLiveMergeRequests;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Uses the configured service token only for a bounded, read-only GitLab MR query. */
@Component
public class GitLabMergeRequestReader implements OpenLiveMergeRequests {
    static final int MAX_BODY_BYTES = 1024 * 1024;

    private final @Nullable CatalogHolder catalogHolder;
    private final @Nullable String fixedApiBase;
    private final @Nullable String fixedToken;
    private final JsonMapper json;
    private final HttpClient http;

    @Autowired
    public GitLabMergeRequestReader(CatalogHolder catalogHolder, JsonMapper json) {
        this.catalogHolder = catalogHolder;
        this.fixedApiBase = null;
        this.fixedToken = null;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    GitLabMergeRequestReader(String baseUrl, String token, JsonMapper json) {
        this.catalogHolder = null;
        this.fixedApiBase = stripSlash(baseUrl) + "/api/v4";
        this.fixedToken = token;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build();
    }

    @Override
    public boolean hasOpen(ProjectSource project) {
        String apiBase;
        String token;
        if (catalogHolder != null) {
            GitLabSettings gl = catalogHolder.current().map(Catalog::gitlab).orElse(null);
            if (gl == null) return false;
            apiBase = stripSlash(gl.baseUrl()) + "/api/v4";
            token = gl.serviceToken();
        } else {
            apiBase = fixedApiBase;
            token = fixedToken;
        }
        if (apiBase == null || token == null || token.isBlank()) return false;
        String encodedPath = encode(project.ref().project());
        String targetBranch = encode(project.liveBranch());
        URI uri = URI.create(apiBase + "/projects/" + encodedPath
                + "/merge_requests?state=opened&target_branch=" + targetBranch + "&per_page=1");
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                .header("PRIVATE-TOKEN", token).header("Accept", "application/json").GET().build();
        try {
            HttpResponse<InputStream> response = http.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream stream = response.body()) {
                if (response.statusCode() != 200) return false;
                // read at most one byte past the limit, so an oversized answer is never held in memory
                byte[] bytes = stream.readNBytes(MAX_BODY_BYTES + 1);
                if (bytes.length > MAX_BODY_BYTES) return false;
                JsonNode body = json.readTree(bytes);
                return body.isArray() && !body.isEmpty();
            }
        } catch (Exception ignored) {
            return false;
        }
    }

    private static String stripSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
