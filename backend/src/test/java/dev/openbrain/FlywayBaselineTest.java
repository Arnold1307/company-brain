package dev.openbrain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

class FlywayBaselineTest extends PostgresTestBase {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void baselineMigrationRunsAndEnablesPgvector() {
        Integer applied = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version = '1' and success", Integer.class);
        Integer vector = jdbc.queryForObject(
                "select count(*) from pg_extension where extname = 'vector'", Integer.class);

        assertThat(applied).isEqualTo(1);
        assertThat(vector).isEqualTo(1);
    }
}
