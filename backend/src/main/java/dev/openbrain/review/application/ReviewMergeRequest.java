package dev.openbrain.review.application;

import dev.openbrain.catalog.Catalog;
import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.ProjectSource;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.ServiceReadScope;
import dev.openbrain.knowledge.application.SearchHit;
import dev.openbrain.knowledge.application.SearchKnowledge;
import dev.openbrain.knowledge.application.SearchQuery;
import dev.openbrain.platform.SecretHit;
import dev.openbrain.platform.SecretScanner;
import dev.openbrain.platform.ai.AiInvalidOutputException;
import dev.openbrain.platform.ai.AiUnavailableException;
import dev.openbrain.platform.ai.ChatModelGateway;
import dev.openbrain.platform.ai.PromptLibrary;
import dev.openbrain.platform.ai.PromptRef;
import dev.openbrain.review.domain.ReviewDecision;
import dev.openbrain.review.domain.ReviewDecision.Passage;
import dev.openbrain.review.domain.ReviewDecision.UntrustedReview;
import dev.openbrain.review.domain.ReviewResult;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Checks a merge-request diff against indexed specifications and domain notes.
 * Approval requires a model pass whose conflicts, if any, do not quote those notes.
 * Missing knowledge, an unreachable model, or an unverifiable answer fail closed.
 */
@Service
public class ReviewMergeRequest {

    private static final Logger log = LoggerFactory.getLogger(ReviewMergeRequest.class);
    private static final int MAX_HITS = 8;

    private final String configuredServiceToken;
    private final CatalogHolder catalogHolder;
    private final SearchKnowledge search;
    private final ChatModelGateway chat;
    private final PromptRef prompt;
    private final SecretScanner secrets = new SecretScanner();

    public ReviewMergeRequest(
            @Value("${open-brain.service-token:}") String configuredServiceToken,
            CatalogHolder catalogHolder,
            SearchKnowledge search,
            ChatModelGateway chat,
            PromptLibrary prompts) {
        this.configuredServiceToken = configuredServiceToken == null ? "" : configuredServiceToken.strip();
        this.catalogHolder = catalogHolder;
        this.search = search;
        this.chat = chat;
        this.prompt = prompts.load("merge-request-review.v1");
    }

    public ReviewResult review(@Nullable String presentedToken, @Nullable MergeRequestReviewInput input) {
        verifyServiceToken(presentedToken);
        if (input == null) {
            throw new ReviewRequestException(400, "DIFF_REQUIRED", "diff fehlt.");
        }
        MergeRequestReviewInput request = input;
        String diff = requireDiff(request);
        List<SecretHit> leaked = secrets.scan(diff);
        if (!leaked.isEmpty()) {
            return ReviewResult.rejected(
                    "SECRET",
                    "Der Diff enthält ein Geheimnis (" + types(leaked) + ") und wird nicht gegen das Fachwissen geprüft.");
        }
        Catalog catalog = catalogHolder.current().orElse(null);
        if (catalog == null) {
            return ReviewResult.rejected(
                    "SETUP_REQUIRED",
                    "Open Brain ist noch nicht eingerichtet. Die Änderung ist nicht freigegeben.");
        }
        Set<SourceId> sources = sourceIds(catalog);
        if (sources.isEmpty()) {
            return ReviewResult.rejected(
                    "NO_MATCHING_KNOWLEDGE",
                    "Keine passende Spezifikation oder Fachnotiz gefunden. Die Änderung ist nicht freigegeben.");
        }
        @Nullable List<String> rawRefs = request.specRefs();
        List<String> specRefs = rawRefs == null ? List.of() : rawRefs;
        List<SearchHit> hits = findHits(sources, ReviewDecision.searchText(request.title(), specRefs, diff), specRefs);
        if (hits.isEmpty()) {
            return ReviewResult.rejected(
                    "NO_MATCHING_KNOWLEDGE",
                    "Keine passende Spezifikation oder Fachnotiz gefunden. Die Änderung ist nicht freigegeben.");
        }
        List<Passage> passages = passages(hits);
        ReviewResult result = ask(request, diff, passages);
        log.info(
                "Merge-Request-Prüfung project={} iid={} ok={}",
                request.project(),
                request.mergeRequestIid(),
                result.ok());
        return result;
    }

    private void verifyServiceToken(@Nullable String presentedToken) {
        if (configuredServiceToken.isEmpty() || presentedToken == null || presentedToken.isBlank()) {
            throw new ReviewRequestException(401, "UNAUTHENTICATED", "Dienst-Token fehlt oder ist ungültig.");
        }
        byte[] expected = configuredServiceToken.getBytes(StandardCharsets.UTF_8);
        byte[] actual = presentedToken.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expected, actual)) {
            throw new ReviewRequestException(401, "UNAUTHENTICATED", "Dienst-Token fehlt oder ist ungültig.");
        }
    }

    private static String requireDiff(MergeRequestReviewInput input) {
        @Nullable String diff = input.diff();
        if (diff == null || diff.isBlank()) {
            throw new ReviewRequestException(400, "DIFF_REQUIRED", "diff fehlt.");
        }
        if (diff.length() > ReviewDecision.MAX_DIFF_CHARS) {
            throw new ReviewRequestException(400, "DIFF_TOO_LARGE", "diff ist zu groß.");
        }
        return diff;
    }

    private List<SearchHit> findHits(Set<SourceId> sources, String text, List<String> specRefs) {
        List<SearchHit> hits = new ArrayList<>(search(sources, text, MAX_HITS));
        for (String ref : specRefs) {
            if (hits.size() >= MAX_HITS || ref == null || ref.isBlank()) {
                continue;
            }
            for (SearchHit extra : search(sources, ref.strip(), 4)) {
                if (hits.size() >= MAX_HITS) {
                    break;
                }
                if (hits.stream().noneMatch(hit -> samePlace(hit, extra))) {
                    hits.add(extra);
                }
            }
        }
        return hits;
    }

    private List<SearchHit> search(Set<SourceId> sources, String text, int limit) {
        return search.search(
                ServiceReadScope.of(sources),
                new SearchQuery(text, Set.of(), List.of(), Set.of(), limit, 0));
    }

    private ReviewResult ask(MergeRequestReviewInput input, String diff, List<Passage> passages) {
        Map<String, Object> variables = Map.of(
                "project", blank(input.project()),
                "title", blank(input.title()),
                "mergeRequest", input.mergeRequestIid() == null ? "" : input.mergeRequestIid().toString(),
                "sourceBranch", blank(input.sourceBranch()),
                "targetBranch", blank(input.targetBranch()),
                "diff", ReviewDecision.neutralise(diff),
                "passages", ReviewDecision.renderPassages(passages));
        try {
            UntrustedReview model = chat.structured(prompt, variables, UntrustedReview.class);
            return ReviewDecision.decide(passages, model == null ? new UntrustedReview(null, List.of()) : model);
        } catch (AiInvalidOutputException invalid) {
            return ReviewDecision.decide(passages, null);
        } catch (AiUnavailableException unavailable) {
            return ReviewDecision.unavailable(passages);
        } catch (RuntimeException failure) {
            log.warn("Merge-Request-Prüfung failed with {}", failure.getClass().getName());
            return ReviewDecision.unavailable(passages);
        }
    }

    private static List<Passage> passages(List<SearchHit> hits) {
        List<Passage> passages = new ArrayList<>();
        for (SearchHit hit : hits) {
            String text = hit.text();
            if (text.length() > ReviewDecision.MAX_PASSAGE_CHARS) {
                text = text.substring(0, ReviewDecision.MAX_PASSAGE_CHARS);
            }
            passages.add(new Passage(hit.path(), ReviewDecision.neutralise(text)));
        }
        return passages;
    }

    private static Set<SourceId> sourceIds(Catalog catalog) {
        Set<SourceId> ids = new LinkedHashSet<>();
        add(ids, catalog.vault().id());
        for (ProjectSource project : catalog.projects()) {
            add(ids, project.ref().id());
        }
        ids.remove(SourceId.UNASSIGNED);
        return ids;
    }

    private static void add(Set<SourceId> ids, @Nullable SourceId id) {
        if (id != null) {
            ids.add(id);
        }
    }

    private static boolean samePlace(SearchHit left, SearchHit right) {
        return left.source().equals(right.source()) && left.path().equals(right.path()) && left.anchor().equals(right.anchor());
    }

    private static String types(List<SecretHit> hits) {
        Set<String> types = new LinkedHashSet<>();
        for (SecretHit hit : hits) {
            types.add(hit.type());
        }
        return String.join(", ", types);
    }

    private static String blank(@Nullable String value) {
        return value == null ? "" : value.strip();
    }
}
