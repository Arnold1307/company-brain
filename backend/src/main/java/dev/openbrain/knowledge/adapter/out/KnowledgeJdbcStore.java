package dev.openbrain.knowledge.adapter.out;

import dev.openbrain.catalog.CatalogHolder;
import dev.openbrain.catalog.CommitSha;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.knowledge.DocumentInput;
import dev.openbrain.knowledge.DocumentType;
import dev.openbrain.knowledge.KnowledgeWriter;
import dev.openbrain.knowledge.LinkInput;
import dev.openbrain.knowledge.PendingEmbedding;
import dev.openbrain.knowledge.SectionInput;
import dev.openbrain.knowledge.SnapshotId;
import dev.openbrain.knowledge.application.DocumentView;
import dev.openbrain.knowledge.application.NoteEntry;
import dev.openbrain.knowledge.application.port.KnowledgeStore;
import dev.openbrain.knowledge.application.Freshness;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionOperations;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Snapshots, documents, chunks and links in PostgreSQL. Every read joins the ACTIVE snapshot and filters with
 * {@code source_id = any(:readable)}, where {@code :readable} is the scope's readable source ids bound as a
 * {@code bigint[]} parameter; an empty scope matches nothing.
 */
@Repository
class KnowledgeJdbcStore implements KnowledgeWriter, KnowledgeStore {

    /** Longer failure reasons are cut; the status page needs the cause, not a whole log. */
    static final int MAX_REASON_LENGTH = 1000;

    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    /** Joins a document {@code d} to its active, readable snapshot {@code s} and its source {@code src}. */
    private static final String READABLE = """
            from document d
            join source_snapshot s on s.id = d.snapshot_id
            join source src on src.id = s.source_id
           where s.status = 'ACTIVE'
             and src.active
             and s.source_id = any(:readable)
            """;

    /** {@link #READABLE}, narrowed to the main state of the vault. */
    private static final String READABLE_VAULT = READABLE + " and src.kind = 'VAULT' and s.ref = 'MAIN'\n";

    private final JdbcClient jdbc;
    private final TransactionOperations tx;
    private final JsonMapper json;
    private final CatalogHolder catalogHolder;

    KnowledgeJdbcStore(JdbcClient jdbc, TransactionOperations tx, JsonMapper json, CatalogHolder catalogHolder) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.json = json;
        this.catalogHolder = catalogHolder;
    }

    // ---------------------------------------------------------------- writing

    @Override
    public SnapshotId beginSnapshot(SourceId source, RefKind ref, CommitSha commit) {
        Long id = jdbc.sql("""
                        insert into source_snapshot (source_id, ref, commit_sha) values (:source, :ref, :commit)
                        returning id
                        """)
                .param("source", source.value())
                .param("ref", ref.name())
                .param("commit", commit.value())
                .query(Long.class)
                .single();
        return new SnapshotId(Objects.requireNonNull(id));
    }

    @Override
    public void addDocument(SnapshotId snapshot, DocumentInput document) {
        tx.executeWithoutResult(status -> {
            lockBuilding(snapshot);
            Long documentId = jdbc.sql("""
                            insert into document (snapshot_id, path, type, title, frontmatter, tags, last_commit,
                                                  last_changed_at, last_author)
                            values (:snapshot, :path, :type, :title, cast(:frontmatter as jsonb), :tags, :lastCommit,
                                    :lastChangedAt, :lastAuthor)
                            returning id
                            """)
                    .param("snapshot", snapshot.value())
                    .param("path", document.path())
                    .param("type", document.type().name())
                    .param("title", document.title())
                    .param("frontmatter", json.writeValueAsString(document.frontmatter()))
                    .param("tags", new SqlArrayValue("text", document.tags().toArray()))
                    .param("lastCommit", document.lastCommit().value())
                    .param("lastChangedAt", Timestamp.from(document.lastChangedAt()))
                    .param("lastAuthor", document.lastAuthor())
                    .query(Long.class)
                    .single();
            int position = 0;
            for (SectionInput section : document.sections()) {
                // an unchanged section takes over an existing embedding only if that embedding came from the
                // configured model with the configured dimension; otherwise the chunk is embedded again
                jdbc.sql("""
                                insert into chunk (document_id, position, heading_path, anchor, text, content_hash,
                                                   secret_masked, embedding, embedding_model)
                                values (:document, :position, :headings, :anchor, :text, :hash, :masked,
                                        (select c.embedding from chunk c
                                          where c.content_hash = :hash and c.embedding is not null
                                            and c.embedding_model = :model and vector_dims(c.embedding) = :dimensions
                                          limit 1),
                                        (select c.embedding_model from chunk c
                                          where c.content_hash = :hash and c.embedding is not null
                                            and c.embedding_model = :model and vector_dims(c.embedding) = :dimensions
                                          limit 1))
                                """)
                        .param("document", documentId)
                        .param("position", position++)
                        .param("headings", new SqlArrayValue("text", section.headingPath().toArray()))
                        .param("anchor", section.anchor())
                        .param("text", section.text())
                        .param("hash", section.contentHash())
                        .param("masked", section.secretMasked())
                        .param("model", catalogHolder.require().ai().embeddingModel())
                        .param("dimensions", catalogHolder.require().ai().embeddingDimensions())
                        .update();
            }
            position = 0;
            for (LinkInput link : document.links()) {
                jdbc.sql("""
                                insert into doc_link (document_id, position, target, heading, alias, embed, status,
                                                      target_path)
                                values (:document, :position, :target, :heading, :alias, :embed, :status, :targetPath)
                                """)
                        .param("document", documentId)
                        .param("position", position++)
                        .param("target", link.target())
                        .param("heading", link.heading())
                        .param("alias", link.alias())
                        .param("embed", link.embed())
                        .param("status", link.status().name())
                        .param("targetPath", link.targetPath())
                        .update();
            }
        });
    }

    @Override
    public void recordCommitsBehind(SnapshotId snapshot, String path, int commitsBehind) {
        if (commitsBehind < 0) {
            throw new IllegalArgumentException("commitsBehind must not be negative");
        }
        tx.executeWithoutResult(status -> {
            lockBuilding(snapshot);
            int updated = jdbc.sql("update document set commits_behind = :n where snapshot_id = :snapshot and path = :path")
                    .param("n", commitsBehind)
                    .param("snapshot", snapshot.value())
                    .param("path", path)
                    .update();
            if (updated != 1) {
                throw new IllegalStateException("no such document in snapshot " + snapshot.value());
            }
        });
    }

    @Override
    public void activate(SnapshotId snapshot) {
        tx.executeWithoutResult(status -> {
            Building b = lockBuilding(snapshot);
            // serialises activations of the same source; the partial unique index guards the rule as well
            jdbc.sql("select id from source where id = :source for update")
                    .param("source", b.sourceId())
                    .query(Long.class)
                    .single();
            List<Long> previous = jdbc.sql("""
                            update source_snapshot set status = 'SUPERSEDED', finished_at = now()
                             where source_id = :source and ref = :ref and status = 'ACTIVE'
                            returning id
                            """)
                    .param("source", b.sourceId())
                    .param("ref", b.ref())
                    .query((rs, n) -> rs.getLong(1))
                    .list();
            for (Long old : previous) {
                jdbc.sql("delete from document where snapshot_id = :id").param("id", old).update();
            }
            jdbc.sql("update source_snapshot set status = 'ACTIVE', finished_at = now() where id = :id")
                    .param("id", snapshot.value())
                    .update();
        });
    }

    @Override
    public void markFailed(SnapshotId snapshot, String reason) {
        String cut = reason.length() > MAX_REASON_LENGTH ? reason.substring(0, MAX_REASON_LENGTH) : reason;
        tx.executeWithoutResult(status -> {
            lockBuilding(snapshot);
            jdbc.sql("delete from document where snapshot_id = :id").param("id", snapshot.value()).update();
            jdbc.sql("""
                            update source_snapshot set status = 'FAILED', failure_reason = :reason, finished_at = now()
                             where id = :id
                            """)
                    .param("reason", cut)
                    .param("id", snapshot.value())
                    .update();
        });
    }

    @Override
    public Optional<CommitSha> activeCommit(SourceId source, RefKind ref) {
        return jdbc.sql("select commit_sha from source_snapshot where source_id = :source and ref = :ref"
                        + " and status = 'ACTIVE'")
                .param("source", source.value())
                .param("ref", ref.name())
                .query(String.class)
                .optional()
                .map(CommitSha::new);
    }

    @Override
    public int failInterruptedBuilds(String reason) {
        String cut = reason.length() > MAX_REASON_LENGTH ? reason.substring(0, MAX_REASON_LENGTH) : reason;
        return Objects.requireNonNull(tx.execute(status -> {
            jdbc.sql("delete from document where snapshot_id in (select id from source_snapshot where status = 'BUILDING')")
                    .update();
            return jdbc.sql("""
                            update source_snapshot set status = 'FAILED', failure_reason = :reason, finished_at = now()
                             where status = 'BUILDING'
                            """)
                    .param("reason", cut)
                    .update();
        }));
    }

    @Override
    public List<PendingEmbedding> pendingEmbeddings(int limit) {
        if (limit < 1 || limit > 500) throw new IllegalArgumentException("limit must be between 1 and 500");
        Boolean rebuilding = jdbc.sql("select rebuilding from embedding_state where singleton = true")
                .query(Boolean.class).optional().orElse(false);
        String column = rebuilding ? "pending_embedding" : "embedding";
        return jdbc.sql("""
                        select c.id, c.text, c.secret_masked from chunk c join document d on d.id = c.document_id
                        join source_snapshot s on s.id = d.snapshot_id
                        where s.status = 'ACTIVE' and c.COLUMN_PLACEHOLDER is null order by c.id limit :limit
                        """.replace("COLUMN_PLACEHOLDER", column))
                .param("limit", limit)
                .query((rs, row) -> new PendingEmbedding(
                        rs.getLong("id"), rs.getString("text"), rs.getBoolean("secret_masked")))
                .list();
    }

    @Override
    public void beginEmbeddingReindex(String model, int dimensions) {
        if (model == null || model.isBlank() || dimensions < 1) throw new IllegalArgumentException("model/dimensions required");
        tx.executeWithoutResult(status -> {
            var state = jdbc.sql("select active_model, active_dimensions, target_model, target_dimensions, rebuilding from embedding_state where singleton = true")
                    .query((rs, row) -> new Object[] {rs.getString(1), rs.getObject(2), rs.getString(3), rs.getInt(4), rs.getBoolean(5)})
                    .optional();
            if (state.isPresent()) {
                Object[] current = state.get();
                String active = (String) current[0];
                Integer activeDimensions = (Integer) current[1];
                String target = (String) current[2];
                int targetDimensions = (int) current[3];
                boolean rebuilding = (boolean) current[4];
                if ((!rebuilding && model.equals(active) && activeDimensions != null && dimensions == activeDimensions)
                        || (rebuilding && model.equals(target) && dimensions == targetDimensions)) return;
            }
            jdbc.sql("""
                    insert into embedding_state(singleton, active_model, active_dimensions, target_model, target_dimensions, rebuilding)
                    values (true, null, null, :model, :dimensions, true)
                    on conflict (singleton) do update set target_model = excluded.target_model,
                      target_dimensions = excluded.target_dimensions, rebuilding = true
                    """).param("model", model).param("dimensions", dimensions).update();
            jdbc.sql("update chunk set pending_embedding = null, pending_embedding_model = null").update();
        });
    }

    @Override
    public void saveEmbedding(long chunkId, float[] vector, String model) {
        if (vector.length == 0) throw new IllegalArgumentException("embedding must not be empty");
        String literal = vectorLiteral(vector);
        boolean rebuilding = jdbc.sql("select rebuilding from embedding_state where singleton = true")
                .query(Boolean.class).optional().orElse(false);
        if (rebuilding) {
            jdbc.sql("update chunk set pending_embedding = cast(:vector as vector), pending_embedding_model = :model where id = :id")
                    .param("vector", literal).param("model", model).param("id", chunkId).update();
        } else {
            jdbc.sql("update chunk set embedding = cast(:vector as vector), embedding_model = :model where id = :id")
                    .param("vector", literal).param("model", model).param("id", chunkId).update();
        }
    }

    @Override
    public boolean finishEmbeddingReindex() {
        return Objects.requireNonNull(tx.execute(status -> {
            Optional<Boolean> rebuilding = jdbc.sql("select rebuilding from embedding_state where singleton = true")
                    .query(Boolean.class).optional();
            if (rebuilding.isEmpty() || !rebuilding.get()) return true;
            Long pending = jdbc.sql("""
                    select count(*) from chunk c join document d on d.id = c.document_id
                    join source_snapshot s on s.id = d.snapshot_id where s.status = 'ACTIVE' and c.pending_embedding is null
                    """).query(Long.class).single();
            if (pending != 0) return false;
            jdbc.sql("update chunk set embedding = pending_embedding, embedding_model = pending_embedding_model, pending_embedding = null, pending_embedding_model = null where pending_embedding is not null").update();
            jdbc.sql("update embedding_state set active_model = target_model, active_dimensions = target_dimensions, rebuilding = false where singleton = true").update();
            return true;
        }));
    }

    private static String vectorLiteral(float[] vector) {
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (!Float.isFinite(vector[i])) throw new IllegalArgumentException("embedding contains a non-finite value");
            if (i > 0) out.append(',');
            out.append(vector[i]);
        }
        return out.append(']').toString();
    }

    private record Building(long sourceId, String ref) {}

    /** Locks the snapshot row; only a snapshot still being built may change. */
    private Building lockBuilding(SnapshotId snapshot) {
        return jdbc.sql("""
                        select source_id, ref from source_snapshot where id = :id and status = 'BUILDING' for update
                        """)
                .param("id", snapshot.value())
                .query((rs, n) -> new Building(rs.getLong("source_id"), rs.getString("ref")))
                .optional()
                .orElseThrow(() -> new IllegalStateException("snapshot " + snapshot.value() + " is not being built"));
    }

    // ---------------------------------------------------------------- reading

    /** Without a ref the source kind decides, inside the scoped query: the vault reads MAIN, a project LIVE. */
    @Override
    public Optional<DocumentView> findDocument(
            AccessScope scope, SourceId source, String path, @Nullable RefKind ref) {
        Optional<Row> row = jdbc.sql("select d.id, d.path, d.type, d.title, d.frontmatter::text as frontmatter, d.tags,"
                        + " d.last_commit, d.last_changed_at, d.last_author, d.commits_behind, s.commit_sha, s.ref,"
                        + " s.source_id\n" + READABLE
                        + " and s.source_id = :source and d.path = :path"
                        + " and s.ref = coalesce(cast(:ref as text),"
                        + " case when src.kind = 'VAULT' then 'MAIN' else 'LIVE' end)")
                .param("readable", readable(scope))
                .param("source", source.value())
                .param("ref", ref == null ? null : ref.name())
                .param("path", path)
                .query(this::row)
                .optional();
        return row.map(r -> r.toView(sections(scope, r.id()), links(scope, r.id())));
    }

    private List<DocumentView.Section> sections(AccessScope scope, long documentId) {
        return jdbc.sql("select c.heading_path, c.anchor, c.text\n from chunk c join (select d.id " + READABLE
                        + ") visible on visible.id = c.document_id where c.document_id = :document order by c.position")
                .param("readable", readable(scope))
                .param("document", documentId)
                .query((rs, n) -> new DocumentView.Section(
                        strings(rs.getArray("heading_path")), rs.getString("anchor"), rs.getString("text")))
                .list();
    }

    private List<DocumentView.Link> links(AccessScope scope, long documentId) {
        return jdbc.sql("select l.target, l.heading, l.alias, l.embed, l.status, l.target_path\n"
                        + " from doc_link l join (select d.id " + READABLE
                        + ") visible on visible.id = l.document_id where l.document_id = :document order by l.position")
                .param("readable", readable(scope))
                .param("document", documentId)
                .query((rs, n) -> new DocumentView.Link(
                        rs.getString("target"),
                        rs.getString("heading"),
                        rs.getString("alias"),
                        rs.getBoolean("embed"),
                        LinkInput.Status.valueOf(rs.getString("status")),
                        rs.getString("target_path")))
                .list();
    }

    @Override
    public List<NoteEntry> vaultNotes(AccessScope scope) {
        return jdbc.sql("select d.path, d.title\n" + READABLE_VAULT + " order by d.path")
                .param("readable", readable(scope))
                .query((rs, n) -> new NoteEntry(rs.getString("path"), rs.getString("title")))
                .list();
    }

    /**
     * Assumes the one vault of the configuration: {@code target_path} is a path inside the vault, and the linking
     * notes are taken from every readable vault snapshot without matching the target's snapshot.
     */
    @Override
    public Optional<List<NoteEntry>> backlinks(AccessScope scope, String path) {
        boolean visible = jdbc.sql("select count(*)\n" + READABLE_VAULT + " and d.path = :path")
                .param("readable", readable(scope))
                .param("path", path)
                .query((rs, n) -> rs.getLong(1))
                .single() > 0;
        if (!visible) {
            return Optional.empty();
        }
        return Optional.of(jdbc.sql("select distinct d.path, d.title\n from doc_link l"
                        + " join (select d.id, d.path, d.title " + READABLE_VAULT + ") d on d.id = l.document_id"
                        + " where l.target_path = :path order by d.path")
                .param("readable", readable(scope))
                .param("path", path)
                .query((rs, n) -> new NoteEntry(rs.getString("path"), rs.getString("title")))
                .list());
    }

    @Override
    public List<NoteLink> vaultLinks(AccessScope scope) {
        return jdbc.sql("select distinct d.path as from_path, l.target_path\n from doc_link l join (select d.id, d.path "
                        + READABLE_VAULT + ") d on d.id = l.document_id where l.target_path is not null")
                .param("readable", readable(scope))
                .query((rs, n) -> new NoteLink(rs.getString("from_path"), rs.getString("target_path")))
                .list();
    }

    @Override
    public List<ProjectMention> projectMentions(AccessScope scope) {
        return jdbc.sql("""
                        select distinct note.path, p.gitlab_path, p.display_name
                          from (select d.path, d.frontmatter -> 'projects' as projects
                        """ + READABLE_VAULT + """
                               ) note
                          cross join lateral jsonb_array_elements_text(
                                   case jsonb_typeof(note.projects)
                                        when 'array' then note.projects
                                        when 'string' then jsonb_build_array(note.projects)
                                        else '[]'::jsonb
                                   end) as named(project)
                          join source p on p.gitlab_path = named.project
                         where p.kind = 'PROJECT' and p.active and p.id = any(:readable)
                        """)
                .param("readable", readable(scope))
                .query((rs, n) -> new ProjectMention(
                        rs.getString("path"), rs.getString("gitlab_path"), rs.getString("display_name")))
                .list();
    }

    /** The scope's readable source ids as a bound {@code bigint[]}; never part of the SQL text. */
    private static SqlArrayValue readable(AccessScope scope) {
        return new SqlArrayValue("bigint", scope.readable().stream().map(SourceId::value).toArray());
    }

    private record Row(
            long id,
            long source,
            String path,
            RefKind ref,
            DocumentType type,
            String title,
            Map<String, Object> frontmatter,
            List<String> tags,
            String commit,
            String lastCommit,
            String lastAuthor,
            Freshness freshness) {

        DocumentView toView(List<DocumentView.Section> sections, List<DocumentView.Link> links) {
            return new DocumentView(
                    new SourceId(source), path, ref, type, title, frontmatter, tags, sections, links, commit,
                    lastCommit, lastAuthor, freshness);
        }
    }

    private Row row(ResultSet rs, int n) throws SQLException {
        return new Row(
                rs.getLong("id"),
                rs.getLong("source_id"),
                rs.getString("path"),
                RefKind.valueOf(rs.getString("ref")),
                DocumentType.valueOf(rs.getString("type")),
                rs.getString("title"),
                json.readValue(rs.getString("frontmatter"), MAP),
                strings(rs.getArray("tags")),
                rs.getString("commit_sha"),
                rs.getString("last_commit"),
                rs.getString("last_author"),
                new Freshness(rs.getInt("commits_behind"), rs.getTimestamp("last_changed_at").toInstant()));
    }

    private static List<String> strings(Array array) throws SQLException {
        return List.of((String[]) array.getArray());
    }
}
