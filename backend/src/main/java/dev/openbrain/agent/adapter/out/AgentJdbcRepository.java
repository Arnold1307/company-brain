package dev.openbrain.agent.adapter.out;

import dev.openbrain.agent.application.port.AgentRepository;
import dev.openbrain.agent.domain.AgentStep;
import dev.openbrain.identity.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

@Repository
class AgentJdbcRepository implements AgentRepository {
    private static final String AGENT_COLUMNS = """
            id, owner_id, name, description, enabled, trigger_type, cron_expression, steps::text as steps,
            max_runtime_min, updated_at
            """;

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    AgentJdbcRepository(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    @Override
    public long insert(UserId owner, Definition definition) {
        Long id = jdbc.queryForObject("""
                insert into agent_definition(owner_id, name, description, visibility, enabled, trigger_type,
                    cron_expression, steps, max_runtime_min)
                values (?, ?, ?, 'private', true, ?, ?, ?::jsonb, ?) returning id
                """, Long.class, owner.value(), definition.name(), definition.description(), definition.trigger(),
                definition.cron(), json.writeValueAsString(definition.steps()), definition.maxRuntimeMin());
        return Objects.requireNonNull(id);
    }

    @Override
    public Optional<AgentView> find(long id, UserId owner) {
        return jdbc.query("select " + AGENT_COLUMNS + " from agent_definition where id = ? and owner_id = ?",
                (rs, n) -> agent(rs), id, owner.value()).stream().findFirst();
    }

    @Override
    public List<AgentView> listOwn(UserId owner) {
        return jdbc.query("select " + AGENT_COLUMNS + " from agent_definition where owner_id = ? order by updated_at desc, id desc",
                (rs, n) -> agent(rs), owner.value());
    }

    @Override
    public boolean delete(long id, UserId owner) {
        return jdbc.update("delete from agent_definition where id = ? and owner_id = ?", id, owner.value()) > 0;
    }

    @Override
    public long insertExecution(long agentId, String trigger, @Nullable String input) {
        Long id = jdbc.queryForObject("""
                insert into agent_execution(agent_id, status, trigger_type, input)
                values (?, 'PENDING', ?, ?) returning id
                """, Long.class, agentId, trigger, input);
        return Objects.requireNonNull(id);
    }

    @Override
    public Optional<List<ExecutionView>> executions(long agentId, UserId owner) {
        if (find(agentId, owner).isEmpty()) return Optional.empty();
        return Optional.of(jdbc.query("""
                select id, status, trigger_type, input, output, error_message, started_at, completed_at
                from agent_execution where agent_id = ? order by started_at desc, id desc limit 50
                """, (rs, n) -> new ExecutionView(rs.getLong("id"), rs.getString("status"),
                rs.getString("trigger_type"), rs.getString("input"), rs.getString("output"),
                rs.getString("error_message"), instant(rs.getTimestamp("started_at")),
                rs.getTimestamp("completed_at") == null ? null : instant(rs.getTimestamp("completed_at"))), agentId));
    }

    @Override
    public Optional<PendingRun> findRun(long executionId) {
        return jdbc.query("""
                select e.id, e.agent_id, a.owner_id, e.status, e.input, a.steps::text as steps
                from agent_execution e join agent_definition a on a.id = e.agent_id
                where e.id = ?
                """, (rs, n) -> new PendingRun(rs.getLong("id"), rs.getLong("agent_id"),
                new UserId(rs.getLong("owner_id")), rs.getString("status"), rs.getString("input"),
                steps(rs.getString("steps"))), executionId).stream().findFirst();
    }

    @Override
    public void markRunning(long executionId) {
        jdbc.update("update agent_execution set status = 'RUNNING' where id = ? and status = 'PENDING'", executionId);
    }

    @Override
    public void finish(long executionId, String status, @Nullable String output, String stepResultsJson,
            @Nullable String error) {
        jdbc.update("""
                update agent_execution set status = ?, output = ?, step_results = ?::jsonb, error_message = ?,
                    completed_at = now()
                where id = ?
                """, status, output, stepResultsJson, error, executionId);
    }

    @Override
    public List<AgentView> enabledCronAgents() {
        return jdbc.query("select " + AGENT_COLUMNS + " from agent_definition where enabled and trigger_type = 'CRON'",
                (rs, n) -> agent(rs));
    }

    @Override
    public Optional<Instant> lastStarted(long agentId) {
        Timestamp last = jdbc.queryForObject("select max(started_at) from agent_execution where agent_id = ?",
                Timestamp.class, agentId);
        return Optional.ofNullable(last).map(Timestamp::toInstant);
    }

    private AgentView agent(ResultSet rs) throws SQLException {
        return new AgentView(rs.getLong("id"), new UserId(rs.getLong("owner_id")), rs.getString("name"),
                rs.getString("description"), rs.getBoolean("enabled"), rs.getString("trigger_type"),
                rs.getString("cron_expression"), steps(rs.getString("steps")), rs.getInt("max_runtime_min"),
                instant(rs.getTimestamp("updated_at")));
    }

    private List<AgentStep> steps(@Nullable String text) {
        return text == null ? List.of() : List.of(json.readValue(text, AgentStep[].class));
    }

    private static Instant instant(@Nullable Timestamp timestamp) {
        return timestamp == null ? Instant.EPOCH : timestamp.toInstant();
    }
}
