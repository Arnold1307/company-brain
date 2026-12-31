package dev.openbrain.context.adapter.out;

import dev.openbrain.context.application.port.UploadRepository;
import dev.openbrain.identity.UserId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class UploadJdbcRepository implements UploadRepository {
    private static final int SNIPPET_CHARS = 240;

    private final JdbcTemplate jdbc;

    UploadJdbcRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public long insert(UserId owner, String filename, String contentType, byte[] content, @Nullable String textContent) {
        Long id = jdbc.queryForObject("""
                insert into upload(owner_id, filename, content_type, size_bytes, content, text_content, chunk_count)
                values (?, ?, ?, ?, ?, ?, 0) returning id
                """, Long.class, owner.value(), filename, contentType, (long) content.length, content, textContent);
        return Objects.requireNonNull(id);
    }

    @Override
    public void replaceChunks(long uploadId, UserId owner, List<String> chunks) {
        jdbc.update("delete from upload_chunk where upload_id = ? and owner_id = ?", uploadId, owner.value());
        if (!chunks.isEmpty()) {
            List<Object[]> batch = new ArrayList<>(chunks.size());
            for (int i = 0; i < chunks.size(); i++) {
                batch.add(new Object[] { uploadId, owner.value(), i, chunks.get(i) });
            }
            jdbc.batchUpdate("""
                    insert into upload_chunk(upload_id, owner_id, position, content)
                    values (?, ?, ?, ?)
                    """, batch);
        }
        jdbc.update("update upload set chunk_count = ? where id = ? and owner_id = ?",
                chunks.size(), uploadId, owner.value());
    }

    @Override
    public Optional<StoredUpload> find(long id, UserId owner) {
        return jdbc.query("""
                select id, filename, coalesce(content_type, 'application/octet-stream') as content_type,
                       size_bytes, content, text_content, chunk_count
                from upload where id = ? and owner_id = ?
                """, (rs, n) -> new StoredUpload(
                rs.getLong("id"),
                rs.getString("filename"),
                rs.getString("content_type"),
                rs.getLong("size_bytes"),
                rs.getBytes("content"),
                rs.getString("text_content"),
                rs.getInt("chunk_count")),
                id, owner.value()).stream().findFirst();
    }

    @Override
    public List<UploadSummary> listOwn(UserId owner) {
        return jdbc.query("""
                select id, filename, coalesce(content_type, 'application/octet-stream') as content_type,
                       size_bytes, chunk_count
                from upload where owner_id = ?
                order by created_at desc, id desc
                """, (rs, n) -> new UploadSummary(
                rs.getLong("id"),
                rs.getString("filename"),
                rs.getString("content_type"),
                rs.getLong("size_bytes"),
                rs.getInt("chunk_count")), owner.value());
    }

    @Override
    public List<UploadSearchHit> search(UserId owner, String query, int limit) {
        int boundedLimit = Math.max(1, Math.min(limit, 50));
        List<UploadSearchHit> fts = jdbc.query("""
                select distinct on (u.id)
                       u.id as upload_id,
                       u.filename,
                       coalesce(u.content_type, 'application/octet-stream') as content_type,
                       ts_headline('german', c.content, q.query,
                           'StartSel=<<, StopSel=>>, MaxFragments=2, MaxWords=25') as snippet,
                       ts_rank_cd(c.tsv, q.query) as rank
                from upload_chunk c
                join upload u on u.id = c.upload_id
                cross join lateral websearch_to_tsquery('german', ?) as q(query)
                where c.owner_id = ?
                  and c.tsv @@ q.query
                order by u.id, rank desc, c.position asc
                """, (rs, n) -> new UploadSearchHit(
                rs.getLong("upload_id"),
                rs.getString("filename"),
                rs.getString("content_type"),
                Objects.requireNonNullElse(rs.getString("snippet"), ""),
                rs.getDouble("rank")), query, owner.value());

        if (!fts.isEmpty()) {
            return fts.stream()
                    .sorted((a, b) -> Double.compare(b.rank(), a.rank()))
                    .limit(boundedLimit)
                    .toList();
        }

        String like = "%" + escapeLike(query) + "%";
        return jdbc.query("""
                select distinct on (u.id)
                       u.id as upload_id,
                       u.filename,
                       coalesce(u.content_type, 'application/octet-stream') as content_type,
                       c.content as chunk_text
                from upload_chunk c
                join upload u on u.id = c.upload_id
                where c.owner_id = ?
                  and c.content ilike ? escape '\\'
                order by u.id, c.position asc
                limit ?
                """, (rs, n) -> new UploadSearchHit(
                rs.getLong("upload_id"),
                rs.getString("filename"),
                rs.getString("content_type"),
                snippet(rs.getString("chunk_text")),
                0.1d), owner.value(), like, boundedLimit);
    }

    @Override
    public boolean delete(long id, UserId owner) {
        return jdbc.update("delete from upload where id = ? and owner_id = ?", id, owner.value()) > 0;
    }

    private static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static String snippet(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return "";
        }
        String collapsed = text.replaceAll("\\s+", " ").strip();
        return collapsed.length() <= SNIPPET_CHARS
                ? collapsed
                : collapsed.substring(0, SNIPPET_CHARS - 1) + "…";
    }
}
