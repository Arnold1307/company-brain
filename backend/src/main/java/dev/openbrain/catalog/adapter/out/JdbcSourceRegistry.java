package dev.openbrain.catalog.adapter.out;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.catalog.SourceKind;
import dev.openbrain.catalog.StoredSource;
import dev.openbrain.catalog.application.port.SourceRegistry;
import java.sql.Array;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

@Repository
class JdbcSourceRegistry implements SourceRegistry {

    private static final String UPSERT = """
            insert into source (kind, gitlab_path, display_name, config, active)
            values (?, ?, ?, ?::jsonb, true)
            on conflict (gitlab_path) do update
               set kind = excluded.kind,
                   display_name = excluded.display_name,
                   config = excluded.config,
                   active = true
            returning id
            """;

    private static final String DEACTIVATE = "update source set active = false where active and not (gitlab_path = any (?))";
    private static final String LIST_ACTIVE = """
            select id, kind, gitlab_path, display_name, config::text as config_json
              from source
             where active
             order by id
            """;
    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    JdbcSourceRegistry(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public SourceId upsert(Entry entry) {
        Long id = jdbc.queryForObject(
                UPSERT,
                Long.class,
                entry.kind().name(),
                entry.gitlabPath(),
                entry.displayName(),
                json.writeValueAsString(entry.config()));
        return new SourceId(Objects.requireNonNull(id));
    }

    @Override
    public void deactivateAllExcept(Collection<String> gitlabPaths) {
        jdbc.update(con -> {
            var statement = con.prepareStatement(DEACTIVATE);
            Array paths = con.createArrayOf("text", gitlabPaths.toArray());
            statement.setArray(1, paths);
            return statement;
        });
    }

    @Override
    public List<StoredSource> listActive() {
        return jdbc.query(LIST_ACTIVE, (rs, rowNum) -> {
            String configJson = rs.getString("config_json");
            Map<String, Object> config =
                    configJson == null || configJson.isBlank() ? Map.of() : json.readValue(configJson, MAP_TYPE);
            return new StoredSource(
                    new SourceId(rs.getLong("id")),
                    SourceKind.valueOf(Objects.requireNonNull(rs.getString("kind"))),
                    Objects.requireNonNull(rs.getString("gitlab_path")),
                    Objects.requireNonNull(rs.getString("display_name")),
                    config);
        });
    }
}
