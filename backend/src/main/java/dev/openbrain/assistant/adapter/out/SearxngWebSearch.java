package dev.openbrain.assistant.adapter.out;

import dev.openbrain.assistant.application.port.WebSearch;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * SearXNG adapter. Off unless {@code open-brain.web-search.searxng-url} is set. Sends only the query text and reads
 * at most {@link #MAX_RESULTS} results; snippets are cut to {@link #MAX_SNIPPET} characters.
 */
@Component
public class SearxngWebSearch implements WebSearch {
    static final int MAX_RESULTS = 5;
    static final int MAX_SNIPPET = 500;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final String baseUrl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    public SearxngWebSearch(@Value("${open-brain.web-search.searxng-url:}") String baseUrl) {
        this.baseUrl = baseUrl == null ? "" : baseUrl.strip().replaceAll("/+$", "");
    }

    public boolean enabled() { return !baseUrl.isEmpty(); }

    @Override
    public List<WebResult> search(String query) {
        if (!enabled() || query == null || query.isBlank()) return List.of();
        try {
            URI uri = URI.create(baseUrl + "/search?format=json&q="
                    + URLEncoder.encode(query, StandardCharsets.UTF_8));
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).GET().build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) return List.of();
            return parse(response.body());
        } catch (IOException unreachable) {
            return List.of();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (IllegalArgumentException malformed) {
            return List.of();
        }
    }

    static List<WebResult> parse(String body) {
        JsonNode root;
        try {
            root = JSON.readTree(body);
        } catch (JacksonException broken) {
            return List.of();
        }
        JsonNode results = root.path("results");
        if (!results.isArray()) return List.of();
        List<WebResult> out = new java.util.ArrayList<>();
        for (JsonNode node : results) {
            if (out.size() == MAX_RESULTS) break;
            String url = node.path("url").asString("");
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue;
            out.add(new WebResult(cut(node.path("title").asString(""), 200), url,
                    cut(node.path("content").asString(""), MAX_SNIPPET)));
        }
        return List.copyOf(out);
    }

    private static String cut(String text, int max) {
        String stripped = text.strip();
        return stripped.length() <= max ? stripped : stripped.substring(0, max);
    }
}
