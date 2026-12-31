package dev.openbrain.drift.adapter.out;

import dev.openbrain.drift.application.port.DriftBudgetStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.time.LocalDate;
import java.sql.Date;

@Repository
public class DriftBudgetJdbcStore implements DriftBudgetStore {
    private final JdbcTemplate jdbc;

    public DriftBudgetJdbcStore(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override public boolean increment(LocalDate utcDay, int limit) {
        return jdbc.update("""
                insert into drift_check_budget(budget_day, checks_used)
                select ?, 1 where ? > 0
                on conflict (budget_day) do update set checks_used = drift_check_budget.checks_used + 1
                  where drift_check_budget.checks_used < ?
                """, Date.valueOf(utcDay), limit, limit) == 1;
    }

    @Override public int used(LocalDate utcDay) {
        return jdbc.query("select checks_used from drift_check_budget where budget_day = ?",
                rs -> rs.next() ? rs.getInt(1) : 0, Date.valueOf(utcDay));
    }
}
