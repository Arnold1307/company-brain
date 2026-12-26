package dev.openbrain.drift.adapter.out;

import dev.openbrain.catalog.SourceId;
import dev.openbrain.drift.application.FindingFilter;
import dev.openbrain.drift.application.FindingView;
import dev.openbrain.drift.application.NewFinding;
import dev.openbrain.drift.domain.DriftFinding;
import dev.openbrain.drift.domain.Evidence;
import dev.openbrain.drift.domain.FindingCheckState;
import dev.openbrain.drift.domain.FindingId;
import dev.openbrain.drift.domain.FindingOrigin;
import dev.openbrain.drift.domain.FindingStatus;
import dev.openbrain.drift.domain.FindingStatusChange;
import dev.openbrain.drift.domain.FindingType;
import dev.openbrain.identity.AccessScope;
import dev.openbrain.identity.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Repository
public class FindingJdbcRepository {

    public record UpsertResult(FindingId id, boolean created, boolean reopened) {}

    private final JdbcClient jdbc;
    private final NamedParameterJdbcTemplate named;
    private final JsonMapper json;

    public FindingJdbcRepository(JdbcClient jdbc, NamedParameterJdbcTemplate named, JsonMapper json) {
        this.jdbc = jdbc;
        this.named = named;
        this.json = json;
    }

    public FindingId upsert(NewFinding finding, UserId actor) {
        return upsertWithOutcome(finding, actor, true).id();
    }

    public FindingId upsertSystem(NewFinding finding) {
        return upsertWithOutcome(finding, null, false).id();
    }

    public UpsertResult upsertWithOutcome(NewFinding finding, UserId actor) {
        return upsertWithOutcome(finding, actor, true);
    }

    public UpsertResult upsertSystemWithOutcome(NewFinding finding) {
        return upsertWithOutcome(finding, null, false);
    }

    private UpsertResult upsertWithOutcome(NewFinding finding, @Nullable UserId actor, boolean recordActor) {
        String evidence = writeEvidence(finding.evidence());
        IntermediateResult result = jdbc.sql("""
                        with existing as (
                            select id, status from drift_finding where fingerprint = :fingerprint
                        ), upserted as (
                            insert into drift_finding(type, source_ids, fingerprint, origin, title, text, evidence, change_id)
                            values (:type, :sources, :fingerprint, :origin, :title, :text, cast(:evidence as jsonb), :change)
                            on conflict (fingerprint) do update set
                                status = case
                                    when drift_finding.type <> 'DOKU_NICHT_GEPFLEGT' and drift_finding.status = 'BEHOBEN' then 'OFFEN'
                                    else drift_finding.status
                                end,
                                status_reason = case
                                    when drift_finding.type <> 'DOKU_NICHT_GEPFLEGT' and drift_finding.status = 'BEHOBEN' then null
                                    else drift_finding.status_reason
                                end,
                                updated_at = case
                                    when drift_finding.type <> 'DOKU_NICHT_GEPFLEGT' and drift_finding.status = 'BEHOBEN' then now()
                                    else drift_finding.updated_at
                                end
                            returning id, (xmax = 0) as created
                        )
                        select u.id, u.created, e.status as previous_status
                        from upserted u
                        left join existing e on true
                        """)
                .param("type", finding.type().name())
                .param("sources", new SqlArrayValue("bigint", finding.sources().stream().map(SourceId::value).toArray()))
                .param("fingerprint", finding.fingerprint().value())
                .param("origin", finding.origin().name())
                .param("title", finding.title())
                .param("text", finding.text())
                .param("evidence", evidence)
                .param("change", finding.changeId())
                .query((rs, rowNum) -> {
                    long id = rs.getLong("id");
                    boolean created = rs.getBoolean("created");
                    String prevStatus = rs.getString("previous_status");
                    boolean reopened = !created && "BEHOBEN".equals(prevStatus) && finding.type() != FindingType.DOKU_NICHT_GEPFLEGT;
                    return new IntermediateResult(id, created, reopened);
                })
                .single();

        if (result.created()) {
            jdbc.sql("insert into drift_finding_status_history(finding_id, to_status, actor_id) values (:id, 'OFFEN', :actor)")
                    .param("id", result.id())
                    .param("actor", recordActor ? Objects.requireNonNull(actor).value() : null)
                    .update();
        } else if (result.reopened()) {
            jdbc.sql("insert into drift_finding_status_history(finding_id, from_status, to_status, actor_id, reason) values (:id, 'BEHOBEN', 'OFFEN', null, 'Wieder aufgetreten')")
                    .param("id", result.id())
                    .update();
        }
        return new UpsertResult(new FindingId(result.id()), result.created(), result.reopened());
    }

    private record IntermediateResult(long id, boolean created, boolean reopened) {}

    /** Resolves obsolete automatic documentation-gap findings, but keeps an accepted finding for its live commit. */
    public void resolveDocGaps(SourceId source, @Nullable String currentFingerprint) {
        jdbc.sql("""
                        with candidates as (
                          select id, status from drift_finding
                          where type = 'DOKU_NICHT_GEPFLEGT' and source_ids = array[:source]::bigint[]
                            and status in ('OFFEN', 'IN_BEARBEITUNG', 'AKZEPTIERT')
                            and (cast(:fingerprint as text) is null or fingerprint <> cast(:fingerprint as text))
                        ), changed as (
                          update drift_finding f set status = 'BEHOBEN', status_reason = 'Dokumentationsstand aktualisiert', updated_at = now()
                          from candidates c where f.id = c.id
                          returning f.id, c.status as prior_status
                        )
                        insert into drift_finding_status_history(finding_id, from_status, to_status, actor_id, reason)
                        select id, prior_status, 'BEHOBEN', null, 'Dokumentationsstand aktualisiert' from changed
                        """)
                .param("source", source.value())
                .param("fingerprint", currentFingerprint)
                .update();
    }

    /**
     * Marks the open findings of a change as not checkable. Their status stays as it is: nothing was searched, so no
     * finding may be resolved on that basis.
     */
    public void markUncheckableForChange(long changeId) {
        jdbc.sql("""
                update drift_finding set check_state = 'NICHT_PRUEFBAR', updated_at = now()
                where change_id = :change and status in ('OFFEN', 'IN_BEARBEITUNG') and check_state <> 'NICHT_PRUEFBAR'
                """).param("change", changeId).update();
    }

    /** A check that searched the vault decided on these findings again, so their check state is current. */
    public void markCheckedForChange(long changeId) {
        jdbc.sql("""
                update drift_finding set check_state = 'GEPRUEFT', updated_at = now()
                where change_id = :change and check_state <> 'GEPRUEFT'
                """).param("change", changeId).update();
    }

    /** Resolves only active automatic findings for a change when a later check no longer confirms them. */
    public void resolveForChange(long changeId) {
        jdbc.sql("""
                with changed as (
                  update drift_finding set status = 'BEHOBEN', status_reason = 'Bei erneuter Prüfung nicht bestätigt', updated_at = now()
                  where change_id = :change and status in ('OFFEN', 'IN_BEARBEITUNG') returning id
                )
                insert into drift_finding_status_history(finding_id, from_status, to_status, actor_id, reason)
                select id, 'OFFEN', 'BEHOBEN', null, 'Bei erneuter Prüfung nicht bestätigt' from changed
                """).param("change", changeId).update();
    }

    /**
     * A documentation gap the check itself resolved becomes actionable again, in its former status, when the same live
     * commit shows code changes without documentation again. A gap whose last status change was made by a person stays
     * as that person left it.
     */
    public void reopenDocGap(SourceId source, String fingerprint) {
        jdbc.sql("""
                        with candidate as (
                          select f.id, coalesce(last.from_status, 'OFFEN') as restored
                          from drift_finding f
                          cross join lateral (
                            select h.from_status, h.to_status, h.actor_id from drift_finding_status_history h
                            where h.finding_id = f.id order by h.id desc limit 1
                          ) last
                          where f.type = 'DOKU_NICHT_GEPFLEGT' and f.source_ids = array[:source]::bigint[]
                            and f.fingerprint = :fingerprint and f.status = 'BEHOBEN'
                            and last.to_status = 'BEHOBEN' and last.actor_id is null
                        ), changed as (
                          update drift_finding f set status = c.restored, status_reason = null, updated_at = now()
                          from candidate c where f.id = c.id
                          returning f.id, f.status
                        )
                        insert into drift_finding_status_history(finding_id, from_status, to_status, actor_id, reason)
                        select id, 'BEHOBEN', status, null, 'Dokumentationslücke erneut festgestellt' from changed
                        """)
                .param("source", source.value())
                .param("fingerprint", fingerprint)
                .update();
    }

    /** Counts the open findings per type that are readable and belong to the given project, without a row limit. */
    public java.util.Map<String, Long> countOpenByType(AccessScope scope, String project) {
        List<Long> readable = scope.readable().stream().map(SourceId::value).toList();
        if (readable.isEmpty()) return java.util.Map.of();
        List<java.util.Map.Entry<String, Long>> rows = jdbc.sql("""
                        select f.type, count(*) as n from drift_finding f
                        where f.source_ids <@ :readable and f.status = 'OFFEN'
                          and exists (select 1 from source s where s.id = any(f.source_ids) and s.gitlab_path = :project)
                        group by f.type order by f.type
                        """)
                .param("readable", new SqlArrayValue("bigint", readable.toArray()))
                .param("project", project)
                .query((rs, row) -> java.util.Map.entry(Objects.requireNonNull(rs.getString("type")), rs.getLong("n")))
                .list();
        return rows.stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                java.util.Map.Entry::getKey, java.util.Map.Entry::getValue));
    }

    public boolean changeStatus(FindingId id, AccessScope scope, FindingStatus status, UserId actor, @Nullable String reason) {
        List<Long> readable = scope.readable().stream().map(SourceId::value).toList();
        if (readable.isEmpty()) return false;
        Optional<FindingView> optionalFinding = findById(scope, id.value());
        if (optionalFinding.isEmpty()) {
            return false;
        }
        FindingView current = optionalFinding.get();
        if (current.status() == status) {
            return true;
        }

        DriftFinding domain = DriftFinding.reconstitute(
                current.type(),
                current.sources(),
                current.origin().name(),
                current.stage(),
                current.text(),
                current.evidence(),
                current.status());

        domain.changeStatus(status, actor, reason);

        return Boolean.TRUE.equals(jdbc.sql("""
                        with candidate as (
                          select id, status from drift_finding
                          where id = :id and source_ids <@ :readable
                          for update
                        ), changed as (
                          update drift_finding f set status = :status, status_reason = :reason, updated_at = now()
                          from candidate c where f.id = c.id and c.status <> :status
                          returning f.id, c.status as previous, f.status as current
                        ), logged as (
                          insert into drift_finding_status_history(finding_id, from_status, to_status, actor_id, reason)
                          select id, previous, current, :actor, :reason from changed returning finding_id
                        ) select exists(select 1 from logged)
                        """)
                .param("id", id.value())
                .param("status", status.name())
                .param("reason", reason != null ? reason.trim() : null)
                .param("actor", actor.value())
                .param("readable", new SqlArrayValue("bigint", readable.toArray()))
                .query(Boolean.class)
                .single());
    }

    private static final String FINDING_SELECT = """
            select f.id, f.type, f.source_ids, f.origin, f.status, f.title, f.text, f.evidence, f.created_at, f.check_state,
                   case when exists (select 1 from change_entry c where c.id = f.change_id and c.stage = 'NOT_LIVE') then 'NOT_LIVE' else 'LIVE' end as stage
            from drift_finding f
            where f.source_ids <@ :readable
            """;

    /** Reads one finding by id, only when every one of its sources is readable in the scope. */
    public Optional<FindingView> findById(AccessScope scope, long id) {
        List<Long> readable = scope.readable().stream().map(SourceId::value).toList();
        if (readable.isEmpty()) return Optional.empty();
        MapSqlParameterSource params = new MapSqlParameterSource("readable", new SqlArrayValue("bigint", readable.toArray()))
                .addValue("id", id);
        return named.query(FINDING_SELECT + " and f.id = :id limit 1", params, (rs, row) -> mapFinding(rs)).stream().findFirst();
    }

    public List<FindingView> list(AccessScope scope, FindingFilter filter) {
        List<Long> readable = scope.readable().stream().map(SourceId::value).toList();
        if (readable.isEmpty()) return List.of();
        StringBuilder sql = new StringBuilder(FINDING_SELECT);
        MapSqlParameterSource params = new MapSqlParameterSource("readable", new SqlArrayValue("bigint", readable.toArray()));
        if (filter.status() != null) {
            sql.append(" and f.status = :status");
            params.addValue("status", filter.status().name());
        }
        if (filter.origin() != null) {
            sql.append(" and f.origin = :origin");
            params.addValue("origin", filter.origin().name());
        }
        if (filter.project() != null && !filter.project().isBlank()) {
            sql.append(" and exists (select 1 from source s where s.id = any(f.source_ids) and s.gitlab_path = :project)");
            params.addValue("project", filter.project());
        }
        if (filter.owner() != null) {
            sql.append(" and exists (select 1 from finding_owner fo where fo.finding_id = f.id and lower(fo.owner) = lower(:owner))");
            params.addValue("owner", filter.owner());
        }
        if (filter.path() != null && !filter.path().isBlank()) {
            // Quotes carry one path, searched areas a list of paths; both are part of the evidence JSON.
            sql.append(" and exists (select 1 from jsonb_array_elements(f.evidence) e where e->>'path' = :path "
                    + "or (e->'paths') @> jsonb_build_array(cast(:path as text)))");
            params.addValue("path", filter.path());
        }
        sql.append(" order by case when exists (select 1 from change_entry c where c.id = f.change_id and c.stage = 'NOT_LIVE') "
                + "then 0 else 1 end, f.created_at desc, f.id desc limit 500");

        List<RawFinding> rawList = named.query(sql.toString(), params, (rs, row) -> mapRawFinding(rs));
        if (rawList.isEmpty()) {
            return List.of();
        }

        List<Long> ids = rawList.stream().map(r -> r.id().value()).toList();
        Map<FindingId, List<FindingStatusChange>> historyByFinding = loadHistoryForFindings(ids);
        Map<FindingId, List<String>> ownersByFinding = loadOwnersForFindings(ids);

        return rawList.stream()
                .map(raw -> new FindingView(
                        raw.id(),
                        raw.type(),
                        raw.sources(),
                        raw.origin(),
                        raw.status(),
                        raw.stage(),
                        raw.title(),
                        raw.text(),
                        raw.evidence(),
                        historyByFinding.getOrDefault(raw.id(), List.of()),
                        raw.createdAt(),
                        ownersByFinding.getOrDefault(raw.id(), List.of()),
                        raw.checkState()))
                .toList();
    }

    private record RawFinding(
            FindingId id,
            FindingType type,
            Set<SourceId> sources,
            FindingOrigin origin,
            FindingStatus status,
            String stage,
            String title,
            String text,
            List<Evidence> evidence,
            Instant createdAt,
            FindingCheckState checkState) {}

    private RawFinding mapRawFinding(ResultSet rs) throws SQLException {
        Long[] ids = (Long[]) rs.getArray("source_ids").getArray();
        List<SourceId> sources = Arrays.stream(ids).map(SourceId::new).toList();
        FindingId id = new FindingId(rs.getLong("id"));
        return new RawFinding(
                id,
                FindingType.valueOf(rs.getString("type")),
                java.util.Set.copyOf(sources),
                FindingOrigin.valueOf(rs.getString("origin")),
                FindingStatus.valueOf(rs.getString("status")),
                rs.getString("stage"),
                rs.getString("title"),
                rs.getString("text"),
                readEvidence(rs.getString("evidence")),
                rs.getTimestamp("created_at").toInstant(),
                FindingCheckState.valueOf(rs.getString("check_state")));
    }

    private Map<FindingId, List<FindingStatusChange>> loadHistoryForFindings(List<Long> findingIds) {
        if (findingIds.isEmpty()) return Map.of();
        MapSqlParameterSource params = new MapSqlParameterSource("ids", new SqlArrayValue("bigint", findingIds.toArray()));
        Map<FindingId, List<FindingStatusChange>> result = new LinkedHashMap<>();
        named.query("""
                select finding_id, from_status, to_status, actor_id, reason, changed_at
                from drift_finding_status_history
                where finding_id = any(:ids)
                order by id
                """, params, rs -> {
            FindingId id = new FindingId(rs.getLong("finding_id"));
            FindingStatusChange change = new FindingStatusChange(
                    rs.getString("from_status") == null ? null : FindingStatus.valueOf(rs.getString("from_status")),
                    FindingStatus.valueOf(rs.getString("to_status")),
                    rs.getObject("actor_id", Long.class) == null ? null : new UserId(rs.getLong("actor_id")),
                    rs.getTimestamp("changed_at").toInstant(),
                    rs.getString("reason"));
            result.computeIfAbsent(id, k -> new ArrayList<>()).add(change);
        });
        return result;
    }

    private Map<FindingId, List<String>> loadOwnersForFindings(List<Long> findingIds) {
        if (findingIds.isEmpty()) return Map.of();
        MapSqlParameterSource params = new MapSqlParameterSource("ids", new SqlArrayValue("bigint", findingIds.toArray()));
        Map<FindingId, List<String>> result = new LinkedHashMap<>();
        named.query("""
                select finding_id, owner
                from finding_owner
                where finding_id = any(:ids)
                order by finding_id, lower(owner), owner
                """, params, rs -> {
            FindingId id = new FindingId(rs.getLong("finding_id"));
            String owner = rs.getString("owner");
            if (owner != null) {
                result.computeIfAbsent(id, k -> new ArrayList<>()).add(owner);
            }
        });
        return result;
    }

    private FindingView mapFinding(ResultSet rs) throws SQLException {
        Long[] ids = (Long[]) rs.getArray("source_ids").getArray();
        List<SourceId> sources = Arrays.stream(ids).map(SourceId::new).toList();
        FindingId id = new FindingId(rs.getLong("id"));
        return new FindingView(
                id,
                FindingType.valueOf(rs.getString("type")),
                java.util.Set.copyOf(sources),
                FindingOrigin.valueOf(rs.getString("origin")),
                FindingStatus.valueOf(rs.getString("status")),
                rs.getString("stage"),
                rs.getString("title"),
                rs.getString("text"),
                readEvidence(rs.getString("evidence")),
                history(id),
                rs.getTimestamp("created_at").toInstant(),
                owners(id),
                FindingCheckState.valueOf(rs.getString("check_state")));
    }

    public void replaceOwners(FindingId finding, Collection<String> owners) {
        jdbc.sql("delete from finding_owner where finding_id = :id").param("id", finding.value()).update();
        for (String owner : owners) {
            jdbc.sql("insert into finding_owner(finding_id, owner) values (:id, :owner) on conflict do nothing")
                    .param("id", finding.value()).param("owner", owner).update();
        }
    }

    private List<String> owners(FindingId finding) {
        return jdbc.sql("select owner from finding_owner where finding_id = :id order by lower(owner), owner")
                .param("id", finding.value()).query((rs, row) -> Objects.requireNonNull(rs.getString("owner"))).list();
    }

    private List<FindingStatusChange> history(FindingId id) {
        return jdbc.sql("select from_status, to_status, actor_id, reason, changed_at from drift_finding_status_history where finding_id = :id order by id")
                .param("id", id.value())
                .query((rs, row) -> new FindingStatusChange(
                        rs.getString("from_status") == null ? null : FindingStatus.valueOf(rs.getString("from_status")),
                        FindingStatus.valueOf(rs.getString("to_status")),
                        rs.getObject("actor_id", Long.class) == null ? null : new UserId(rs.getLong("actor_id")),
                        rs.getTimestamp("changed_at").toInstant(),
                        rs.getString("reason")))
                .list();
    }

    private String writeEvidence(List<Evidence> evidence) {
        List<java.util.Map<String, Object>> data = new ArrayList<>();
        for (Evidence item : evidence) {
            if (item instanceof dev.openbrain.drift.domain.Quote quote) {
                data.add(java.util.Map.of("kind", "QUOTE", "source", quote.source().value(), "path", quote.path(),
                        "ref", quote.ref().name(), "commit", quote.commit().value(), "text", quote.text()));
            } else if (item instanceof dev.openbrain.drift.domain.SearchedArea area) {
                data.add(java.util.Map.of("kind", "SEARCHED_AREA", "source", area.source().value(), "paths", area.paths(),
                        "rejectedCandidates", area.rejectedCandidates()));
            }
        }
        return json.writeValueAsString(data);
    }

    private List<Evidence> readEvidence(String value) {
        try {
            JsonNode node = json.readTree(value);
            List<Evidence> result = new ArrayList<>();
            for (JsonNode item : node) {
                long source = item.get("source").asLong();
                if (item.get("kind").asString().equals("QUOTE")) {
                    result.add(new dev.openbrain.drift.domain.Quote(new SourceId(source), item.get("path").asString(),
                            dev.openbrain.catalog.RefKind.valueOf(item.get("ref").asString()), item.get("commit").asString(),
                            item.get("text").asString()));
                } else {
                    List<String> paths = strings(item.get("paths"));
                    List<String> rejected = strings(item.get("rejectedCandidates"));
                    result.add(new dev.openbrain.drift.domain.SearchedArea(new SourceId(source), paths, rejected));
                }
            }
            return List.copyOf(result);
        } catch (RuntimeException e) {
            throw new IllegalStateException("Stored finding evidence is invalid", e);
        }
    }

    private static List<String> strings(JsonNode node) {
        List<String> values = new ArrayList<>();
        for (JsonNode item : node) values.add(item.asString());
        return List.copyOf(values);
    }
}
