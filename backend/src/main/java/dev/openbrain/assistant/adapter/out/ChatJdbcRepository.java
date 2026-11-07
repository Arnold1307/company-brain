package dev.openbrain.assistant.adapter.out;

import dev.openbrain.assistant.application.ChatId;
import dev.openbrain.assistant.application.ChatMessageView;
import dev.openbrain.assistant.application.ChatView;
import dev.openbrain.assistant.application.port.ChatRepository;
import dev.openbrain.assistant.domain.Citation;
import dev.openbrain.assistant.domain.Mode;
import dev.openbrain.catalog.RefKind;
import dev.openbrain.catalog.SourceId;
import dev.openbrain.identity.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ChatJdbcRepository implements ChatRepository {
    private final JdbcTemplate jdbc;
    public ChatJdbcRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override public ChatId create(UserId owner) {
        Long id = jdbc.queryForObject("insert into chat(owner_id) values (?) returning id", Long.class, owner.value());
        return new ChatId(java.util.Objects.requireNonNull(id));
    }

    @Override public void append(ChatId chat, UserId owner, String role, String text, Mode mode, List<Citation> citations,
            Set<SourceId> sources) {
        Long messageId = jdbc.queryForObject("""
                insert into chat_message(chat_id, role, text, mode)
                select id, ?, ?, ? from chat where id = ? and owner_id = ? returning id
                """, Long.class, role, text, mode.name(), chat.value(), owner.value());
        if (messageId == null) throw new ChatNotFound();
        for (Citation citation : citations) {
            jdbc.update("""
                    insert into chat_citation(message_id, citation_id, source_id, path, anchor, ref, commit_sha, not_live)
                    values (?, ?, ?, ?, ?, ?, ?, ?)
                    """, messageId, citation.id(), citation.source().value(), citation.path(), citation.anchor(),
                    citation.ref().name(), citation.commit(), citation.notLive());
        }
        for (SourceId source : sources) {
            jdbc.update("insert into chat_message_source(message_id, source_id) values (?, ?)", messageId, source.value());
        }
    }

    @Override public Optional<ChatView> find(ChatId chat, UserId owner) {
        List<ChatMeta> metas = jdbc.query("select id, created_at from chat where id = ? and owner_id = ?",
                (rs, row) -> new ChatMeta(rs.getLong("id"), rs.getTimestamp("created_at").toInstant()),
                chat.value(), owner.value());
        if (metas.isEmpty()) return Optional.empty();
        List<ChatMessageView> messages = jdbc.query("""
                select id, role, text, mode, created_at from chat_message where chat_id = ? order by id
                """, (rs, row) -> {
            long id = rs.getLong("id");
            return new ChatMessageView(id, rs.getString("role"), rs.getString("text"),
                    Mode.valueOf(rs.getString("mode")), citations(id), messageSources(id), false,
                    rs.getTimestamp("created_at").toInstant());
        }, chat.value());
        ChatMeta meta = metas.getFirst();
        return Optional.of(new ChatView(new ChatId(meta.id()), meta.createdAt(), messages));
    }

    @Override public List<SourceId> citedSources(ChatId chat, UserId owner) {
        return jdbc.query("""
                select distinct c.source_id from chat_citation c join chat_message m on m.id = c.message_id
                join chat h on h.id = m.chat_id where h.id = ? and h.owner_id = ?
                """, (rs, row) -> new SourceId(rs.getLong(1)), chat.value(), owner.value());
    }

    private List<Citation> citations(long message) {
        return jdbc.query("""
                select citation_id, source_id, path, anchor, ref, commit_sha, not_live
                from chat_citation where message_id = ? order by citation_id
                """, (rs, row) -> new Citation(rs.getString("citation_id"), new SourceId(rs.getLong("source_id")),
                rs.getString("path"), rs.getString("anchor"), RefKind.valueOf(rs.getString("ref")),
                rs.getString("commit_sha"), rs.getBoolean("not_live")), message);
    }

    private List<SourceId> messageSources(long message) {
        return jdbc.query("select source_id from chat_message_source where message_id = ? order by source_id",
                (rs, row) -> new SourceId(rs.getLong(1)), message);
    }

    private record ChatMeta(long id, Instant createdAt) {}
    public static final class ChatNotFound extends RuntimeException {}
}
