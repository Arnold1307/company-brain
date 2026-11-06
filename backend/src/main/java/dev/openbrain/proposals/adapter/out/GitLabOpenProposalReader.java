package dev.openbrain.proposals.adapter.out;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.proposals.application.port.OpenProposalsReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads open merge requests in the configured vault only, using the current user's read API token. */
@Component
public final class GitLabOpenProposalReader implements OpenProposalsReader {
    private final String apiBase;
    private final String vaultProject;
    private final JsonMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public GitLabOpenProposalReader(Catalog catalog, JsonMapper json) {
        this.apiBase = catalog.gitlab().baseUrl().replaceAll("/+$", "") + "/api/v4";
        this.vaultProject = catalog.vault().project();
        this.json = json;
    }

    @Override
    public List<OpenProposalsReader.Proposal> list(String userReadApiPat) {
        if (userReadApiPat == null || userReadApiPat.isBlank()) throw new OpenProposalsReader.Unavailable();
        URI uri = URI.create(apiBase + "/projects/" + encode(vaultProject)
                + "/merge_requests?state=opened&per_page=100&order_by=created_at&sort=desc");
        HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                .header("PRIVATE-TOKEN", userReadApiPat).header("Accept", "application/json").GET().build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() == 401 || response.statusCode() == 403 || response.statusCode() == 404) {
                throw new OpenProposalsReader.NotReadable();
            }
            if (response.statusCode() != 200 || response.body().length() > 1_000_000) throw new OpenProposalsReader.Unavailable();
            JsonNode body = json.readTree(response.body());
            if (!body.isArray()) throw new OpenProposalsReader.Unavailable();
            List<OpenProposalsReader.Proposal> result = new ArrayList<>();
            for (JsonNode item : body) {
                result.add(new OpenProposalsReader.Proposal(item.path("iid").asLong(), item.path("title").asString(""),
                        item.path("web_url").asString(""), item.path("source_branch").asString(""),
                        item.path("created_at").asString("")));
            }
            return List.copyOf(result);
        } catch (OpenProposalsReader.Unavailable e) {
            throw e;
        } catch (OpenProposalsReader.NotReadable e) {
            throw e;
        } catch (Exception e) {
            throw new Unavailable();
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
