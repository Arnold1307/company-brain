package dev.openbrain.context.adapter.out;

import dev.openbrain.context.application.port.UploadRepository;
import dev.openbrain.identity.UserId;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class UploadJdbcRepository implements UploadRepository {
    private final JdbcTemplate jdbc;

    UploadJdbcRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public long insert(UserId owner, String filename, String contentType, byte[] content, @Nullable String textContent) {
        Long id = jdbc.queryForObject("""
                insert into upload(owner_id, filename, content_type, size_bytes, content, text_content)
                values (?, ?, ?, ?, ?, ?) returning id
                """, Long.class, owner.value(), filename, contentType, (long) content.length, content, textContent);
        return java.util.Objects.requireNonNull(id);
    }

    @Override
    public Optional<StoredUpload> find(long id, UserId owner) {
        return jdbc.query("""
                select id, filename, content_type, size_bytes, content from upload where id = ? and owner_id = ?
                """, (rs, n) -> new StoredUpload(rs.getLong("id"), rs.getString("filename"),
                rs.getString("content_type"), rs.getLong("size_bytes"), rs.getBytes("content")),
                id, owner.value()).stream().findFirst();
    }

    @Override
    public List<UploadSummary> listOwn(UserId owner) {
        return jdbc.query("""
                select id, filename, content_type, size_bytes from upload where owner_id = ?
                order by created_at desc, id desc
                """, (rs, n) -> new UploadSummary(rs.getLong("id"), rs.getString("filename"),
                rs.getString("content_type"), rs.getLong("size_bytes")), owner.value());
    }

    @Override
    public boolean delete(long id, UserId owner) {
        return jdbc.update("delete from upload where id = ? and owner_id = ?", id, owner.value()) > 0;
    }
}
