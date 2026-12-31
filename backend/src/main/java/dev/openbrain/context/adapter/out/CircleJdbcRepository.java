package dev.openbrain.context.adapter.out;

import dev.openbrain.context.application.CircleView;
import dev.openbrain.context.application.CircleView.ItemView;
import dev.openbrain.context.application.port.CircleRepository;
import dev.openbrain.identity.UserId;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class CircleJdbcRepository implements CircleRepository {
    private final JdbcTemplate jdbc;

    CircleJdbcRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public long insert(UserId owner, String name, @Nullable String description, String visibility, List<ItemView> items) {
        Long id = jdbc.queryForObject("""
                insert into context_circle(owner_id, name, description, visibility)
                values (?, ?, ?, ?) returning id
                """, Long.class, owner.value(), name, description, visibility);
        long circleId = java.util.Objects.requireNonNull(id);
        insertItems(circleId, items);
        return circleId;
    }

    @Override
    public boolean replace(long id, UserId owner, String name, @Nullable String description, String visibility,
            List<ItemView> items) {
        int updated = jdbc.update("""
                update context_circle set name = ?, description = ?, visibility = ?, updated_at = now()
                where id = ? and owner_id = ?
                """, name, description, visibility, id, owner.value());
        if (updated == 0) return false;
        jdbc.update("delete from context_item where circle_id = ?", id);
        insertItems(id, items);
        return true;
    }

    @Override
    public boolean delete(long id, UserId owner) {
        return jdbc.update("delete from context_circle where id = ? and owner_id = ?", id, owner.value()) > 0;
    }

    @Override
    public Optional<CircleView> find(long id, UserId viewer) {
        List<CircleView> found = jdbc.query("""
                select id, owner_id, name, description, visibility, updated_at from context_circle
                where id = ? and (owner_id = ? or visibility = 'shared')
                """, (rs, n) -> header(rs), id, viewer.value());
        return found.stream().findFirst().map(this::withItems);
    }

    @Override
    public List<CircleView> listOwn(UserId owner) {
        List<CircleView> rows = jdbc.query("""
                select id, owner_id, name, description, visibility, updated_at from context_circle
                where owner_id = ? order by updated_at desc, id desc
                """, (rs, n) -> header(rs), owner.value());
        return rows.stream().map(this::withItems).toList();
    }

    private static CircleView header(java.sql.ResultSet rs) throws java.sql.SQLException {
        Timestamp updated = rs.getTimestamp("updated_at");
        return new CircleView(rs.getLong("id"), new UserId(rs.getLong("owner_id")), rs.getString("name"),
                rs.getString("description"), rs.getString("visibility"), List.of(),
                updated == null ? Instant.EPOCH : updated.toInstant());
    }

    private CircleView withItems(CircleView header) {
        List<ItemView> items = jdbc.query("""
                select id, type, name, active, requires_auth, payload::text as payload from context_item
                where circle_id = ? order by position, id
                """, (rs, n) -> new ItemView(rs.getLong("id"), rs.getString("type"), rs.getString("name"),
                rs.getBoolean("active"), rs.getBoolean("requires_auth"), rs.getString("payload")), header.id());
        return new CircleView(header.id(), header.owner(), header.name(), header.description(), header.visibility(),
                items, header.updatedAt());
    }

    private void insertItems(long circleId, List<ItemView> items) {
        List<ItemView> list = new ArrayList<>(items);
        for (int position = 0; position < list.size(); position++) {
            ItemView item = list.get(position);
            jdbc.update("""
                    insert into context_item(circle_id, type, name, active, requires_auth, payload, position)
                    values (?, ?, ?, ?, ?, ?::jsonb, ?)
                    """, circleId, item.type(), item.name(), item.active(), item.requiresAuth(), item.payload(),
                    position);
        }
    }
}
