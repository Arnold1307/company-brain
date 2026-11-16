package dev.openbrain.proposals.adapter.out;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.proposals.application.port.OpenProposalsReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads open merge requests and proposal branches of the configured vault only, with the current user's read API token.
 * Every request names the vault project; no other project is ever asked.
 */
@Component
public final class GitLabOpenProposalReader implements OpenProposalsReader {
    static final String BRANCH_PREFIX = "open-brain/";
    private static final int LIMIT = 25;
    private static final int MAX_DIFF = 20_000;
    private static final int MAX_BODY = 5_000_000;

    private final CatalogHolder catalogHolder;
    private final JsonMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    public GitLabOpenProposalReader(CatalogHolder catalogHolder, JsonMapper json) {
        this.catalogHolder = catalogHolder;
        this.json = json;
    }

    @Override
    public OpenProposals list(String userReadApiPat) {
        if (userReadApiPat == null || userReadApiPat.isBlank()) throw new Unavailable();
        Catalog catalog = catalogHolder.require();
        String apiBase = catalog.gitlab().baseUrl().replaceAll("/+$", "") + "/api/v4";
        String vaultProject = catalog.vault().project();
        String mainBranch = catalog.vaultSettings().mainBranch();
        String project = "/projects/" + encode(vaultProject);

        List<MergeRequest> mergeRequests = new ArrayList<>();
        Set<String> sourceBranches = new HashSet<>();
        for (JsonNode item : array(apiBase, userReadApiPat, project
                + "/merge_requests?state=opened&order_by=created_at&sort=desc&per_page=" + LIMIT)) {
            long iid = item.path("iid").asLong();
            String source = item.path("source_branch").asString("");
            sourceBranches.add(source);
            boolean draft = item.path("draft").asBoolean(item.path("work_in_progress").asBoolean(false));
            mergeRequests.add(new MergeRequest(iid, item.path("title").asString(""), item.path("web_url").asString(""),
                    source, draft ? "DRAFT" : "OPEN", item.path("author").path("username").asString(""),
                    item.path("created_at").asString(""),
                    diffs(apiBase, userReadApiPat, project + "/merge_requests/" + iid + "/changes", "changes")));
        }

        List<Branch> branches = new ArrayList<>();
        for (JsonNode item : array(apiBase, userReadApiPat, project
                + "/repository/branches?search=" + encode(BRANCH_PREFIX) + "&per_page=" + LIMIT)) {
            String name = item.path("name").asString("");
            if (!name.startsWith(BRANCH_PREFIX) || sourceBranches.contains(name)) continue;
            JsonNode commit = item.path("commit");
            branches.add(new Branch(name, item.path("web_url").asString(""), "BRANCH",
                    commit.path("author_name").asString(""), commit.path("created_at").asString(""),
                    diffs(apiBase, userReadApiPat, project + "/repository/compare?from=" + encode(mainBranch)
                            + "&to=" + encode(name), "diffs")));
        }
        return new OpenProposals(mergeRequests, branches);
    }

    private List<FileDiff> diffs(String apiBase, String pat, String path, String key) {
        JsonNode body;
        try {
            body = get(apiBase, pat, path);
        } catch (NotReadable gone) {
            // the merge request or branch was closed between two calls: it is listed without a diff
            return List.of();
        }
        List<FileDiff> files = new ArrayList<>();
        for (JsonNode item : body.path(key)) {
            String text = item.path("diff").asString("");
            boolean truncated = text.length() > MAX_DIFF;
            files.add(new FileDiff(item.path("old_path").asString(""), item.path("new_path").asString(""),
                    item.path("new_file").asBoolean(false), item.path("deleted_file").asBoolean(false),
                    item.path("renamed_file").asBoolean(false), truncated,
                    truncated ? text.substring(0, MAX_DIFF) : text));
        }
        return List.copyOf(files);
    }

    private JsonNode array(String apiBase, String pat, String path) {
        JsonNode body = get(apiBase, pat, path);
        if (!body.isArray()) throw new Unavailable();
        return body;
    }

    private JsonNode get(String apiBase, String pat, String path) {
        HttpRequest request = HttpRequest.newBuilder(URI.create(apiBase + path)).timeout(Duration.ofSeconds(10))
                .header("PRIVATE-TOKEN", pat).header("Accept", "application/json").GET().build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status == 401 || status == 403 || status == 404) throw new NotReadable();
            if (status != 200 || response.body().length() > MAX_BODY) throw new Unavailable();
            return json.readTree(response.body());
        } catch (NotReadable | Unavailable known) {
            throw known;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new Unavailable();
        } catch (Exception failure) {
            throw new Unavailable();
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
