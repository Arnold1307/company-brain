package dev.openbrain.assistant.adapter.out;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class TranslationCacheJdbcRepository {
    private final JdbcClient jdbc;

    public TranslationCacheJdbcRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

    public Optional<String> find(String contentHash, String promptVersion) {
        return jdbc.sql("select translation from translation_cache where content_hash = :hash and prompt_version = :version")
                .param("hash", contentHash).param("version", promptVersion).query(String.class).optional();
    }

    public String putIfAbsent(String contentHash, String promptVersion, String translation) {
        jdbc.sql("""
                insert into translation_cache(content_hash, prompt_version, translation)
                values (:hash, :version, :translation)
                on conflict (content_hash, prompt_version) do nothing
                """)
                .param("hash", contentHash).param("version", promptVersion).param("translation", translation).update();
        return find(contentHash, promptVersion).orElse(translation);
    }
}
