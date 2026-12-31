package dev.openbrain.knowledge.application;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.platform.ai.EmbeddingGateway;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Service;

/**
 * Hybrid search over separate, strictly access-scoped full-text and vector candidate lists (RRF k=60).
 *
 * <p>{@link SearchHit#score()} is the fused RRF score normalised to {@code 0..1}: it is divided by the best
 * achievable fused score for the ranking lists that returned results, so {@code 1.0} means "ranked first in
 * every list that contributed". {@link SearchQuery#minScore()} is compared with this normalised value.
 */
@Service
public class SearchKnowledge {
    private static final int RRF_K = 60;
    private static final String CANDIDATES = """
            from chunk c
            join document d on d.id = c.document_id
            join source_snapshot s on s.id = d.snapshot_id
            join source src on src.id = s.source_id
            where s.status = 'ACTIVE' and src.active
              and s.source_id = any(:sources)
              and s.ref = any(:refs)
              and ((src.kind = 'VAULT' and s.ref = 'MAIN')
                   or (src.kind = 'PROJECT' and s.ref in ('LIVE', 'DEVELOP')))
              and (cardinality(:paths) = 0 or d.path like any(:paths))
              and not (src.kind = 'PROJECT' and s.ref = 'DEVELOP' and exists (
                  select 1 from chunk lc join document ld on ld.id = lc.document_id
                  join source_snapshot ls on ls.id = ld.snapshot_id
                  where ls.source_id = s.source_id and ls.ref = 'LIVE' and ls.status = 'ACTIVE'
                    and lc.content_hash = c.content_hash
              ))
            """;

    private final JdbcClient jdbc;
    private final EmbeddingGateway embeddings;
    private final CatalogHolder catalogHolder;

    public SearchKnowledge(JdbcClient jdbc, EmbeddingGateway embeddings, CatalogHolder catalogHolder) {
        this.jdbc = jdbc;
        this.embeddings = embeddings;
        this.catalogHolder = catalogHolder;
    }

    public List<SearchHit> search(AccessScope scope, SearchQuery query) {
        String text = query.text().strip();
        if (text.isEmpty() || scope.readable().isEmpty()) return List.of();
        Set<SourceId> readable = new HashSet<>(scope.readable());
        if (!query.sources().isEmpty()) readable.retainAll(query.sources());
        if (readable.isEmpty()) return List.of();
        Set<RefKind> refs = query.refs().isEmpty()
                ? Set.of(RefKind.MAIN, RefKind.LIVE, RefKind.DEVELOP)
                : query.refs();
        var params = new Params(
                new SqlArrayValue("bigint", readable.stream().map(SourceId::value).toArray()),
                new SqlArrayValue("text", refs.stream().map(Enum::name).toArray()),
                new SqlArrayValue("text", query.pathGlobs().stream().map(SearchKnowledge::likePattern).toArray()));

        List<Candidate> fullText = fullText(text, params, query.limit());
        List<Candidate> vector = List.of();
        var ai = catalogHolder.require().ai();
        if (activeEmbeddingModel().filter(ai.embeddingModel()::equals).isPresent()) {
            try {
                List<float[]> values = embeddings.embed(List.of(text));
                if (values.size() == 1 && values.getFirst().length == ai.embeddingDimensions()) {
                    vector = vector(values.getFirst(), params, query.limit());
                }
            } catch (RuntimeException ignored) {
                // Embeddings are an optional ranking signal; the scoped full-text result remains usable.
            }
        }
        Map<Long, Ranked> merged = new HashMap<>();
        addRanked(merged, fullText);
        addRanked(merged, vector);
        int contributingLists = (fullText.isEmpty() ? 0 : 1) + (vector.isEmpty() ? 0 : 1);
        double bestPossible = contributingLists / (double) (RRF_K + 1);
        return merged.values().stream()
                .map(ranked -> ranked.toHit(bestPossible))
                .filter(hit -> hit.score() >= query.minScore())
                .sorted(Comparator.comparing(SearchHit::notLive)
                        .thenComparing(SearchHit::score, Comparator.reverseOrder()))
                .limit(query.limit())
                .toList();
    }

    private java.util.Optional<String> activeEmbeddingModel() {
        return jdbc.sql("select active_model from embedding_state where singleton = true")
                .query(String.class).optional();
    }

    private List<Candidate> fullText(String text, Params params, int limit) {
        String sql = """
                with q as (select plainto_tsquery('german', :text) || plainto_tsquery('english', :text) as value)
                select c.id, s.source_id, d.path, c.anchor, s.ref, s.commit_sha, d.commits_behind,
                       d.last_changed_at, c.text,
                       (src.kind = 'PROJECT' and s.ref = 'DEVELOP') as not_live,
                       ts_rank_cd(c.tsv, (select value from q)) as rank_score
                """ + CANDIDATES + " and numnode((select value from q)) > 0 and c.tsv @@ (select value from q)"
                + " order by rank_score desc, c.id limit :limit";
        return jdbc.sql(sql)
                .param("text", text).param("sources", params.sources()).param("refs", params.refs())
                .param("paths", params.paths()).param("limit", limit)
                .query((rs, row) -> candidate(rs))
                .list();
    }

    private List<Candidate> vector(float[] vector, Params params, int limit) {
        String sql = """
                select c.id, s.source_id, d.path, c.anchor, s.ref, s.commit_sha, d.commits_behind,
                       d.last_changed_at, c.text,
                       (src.kind = 'PROJECT' and s.ref = 'DEVELOP') as not_live,
                       1 - (c.embedding <=> cast(:vector as vector)) as rank_score
                """ + CANDIDATES + " and c.embedding is not null"
                + " and c.embedding_model = (select active_model from embedding_state where singleton = true)"
                + " order by c.embedding <=> cast(:vector as vector), c.id limit :limit";
        return jdbc.sql(sql)
                .param("vector", vectorLiteral(vector)).param("sources", params.sources()).param("refs", params.refs())
                .param("paths", params.paths()).param("limit", limit)
                .query((rs, row) -> candidate(rs))
                .list();
    }

    private static Candidate candidate(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Candidate(rs.getLong("id"), new SearchHit(
                new SourceId(rs.getLong("source_id")), rs.getString("path"), rs.getString("anchor"),
                RefKind.valueOf(rs.getString("ref")), new dev.openbrain.catalog.CommitSha(rs.getString("commit_sha")),
                new Freshness(rs.getInt("commits_behind"),
                        rs.getTimestamp("last_changed_at").toInstant()),
                rs.getString("text"), 0, rs.getBoolean("not_live")));
    }

    private static void addRanked(Map<Long, Ranked> merged, List<Candidate> candidates) {
        for (int i = 0; i < candidates.size(); i++) {
            Candidate candidate = candidates.get(i);
            double contribution = 1d / (RRF_K + i + 1);
            merged.compute(candidate.id(), (id, old) -> old == null
                    ? new Ranked(candidate, contribution)
                    : new Ranked(candidate, old.score() + contribution));
        }
    }

    private static String likePattern(String glob) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < glob.length(); i++) {
            char ch = glob.charAt(i);
            if (ch == '\\') out.append("\\\\");
            else if (ch == '%') out.append("\\%");
            else if (ch == '_') out.append("\\_");
            else if (ch == '*') {
                if (i + 1 < glob.length() && glob.charAt(i + 1) == '*') { out.append('%'); i++; }
                else out.append('%');
            } else if (ch == '?') out.append('_');
            else out.append(ch);
        }
        return out.toString();
    }

    private static String vectorLiteral(float[] values) {
        List<String> parts = new ArrayList<>(values.length);
        for (float value : values) {
            if (!Float.isFinite(value)) throw new IllegalArgumentException("embedding contains a non-finite value");
            parts.add(Float.toString(value));
        }
        return "[" + String.join(",", parts) + "]";
    }

    private record Params(SqlArrayValue sources, SqlArrayValue refs, SqlArrayValue paths) {}
    private record Candidate(long id, SearchHit hit) {}
    private record Ranked(Candidate candidate, double score) {
        SearchHit toHit(double bestPossible) {
            SearchHit h = candidate.hit();
            double normalised = bestPossible > 0 ? Math.min(1d, score / bestPossible) : 0d;
            return new SearchHit(h.source(), h.path(), h.anchor(), h.ref(), h.commit(), h.freshness(), h.text(), normalised, h.notLive());
        }
    }
}
