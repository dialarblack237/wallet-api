package com.example.wallet.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Runs the real SQL migrations (Flyway on, Hibernate in validate mode), so a mismatch between
 * V1__init.sql and the JPA entities fails the context start-up.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:wallet_flyway;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.flyway.enabled=true",
        "spring.flyway.locations=classpath:db/migration",
        "spring.jpa.hibernate.ddl-auto=validate",
        "app.bootstrap.admin-email=",
        "app.bootstrap.admin-password=",
        "app.dev-data.enabled=false"
})
@ActiveProfiles("test")
class FlywayMigrationIT {

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void versionOneWasAppliedSuccessfully() {
        Integer applied = jdbc.queryForObject(
                "SELECT COUNT(*) FROM \"flyway_schema_history\" WHERE \"version\" = '1' AND \"success\" = TRUE",
                Integer.class);
        assertEquals(1, applied);
    }

    @Test
    void expectedTablesExist() {
        List<String> tables = jdbc.queryForList(
                "SELECT LOWER(table_name) FROM information_schema.tables WHERE table_schema = 'PUBLIC'",
                String.class);
        assertTrue(tables.containsAll(List.of("users", "accounts", "wallet_transactions", "ledger_entries")),
                "tables found: " + tables);
    }

    @Test
    void negativeBalanceIsRejectedByTheDatabase() {
        jdbc.update("INSERT INTO users (email, password, display_name, user_role, created_at, updated_at) "
                + "VALUES ('fw@it.test', 'x', 'fw', 'USER', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)");
        Long userId = jdbc.queryForObject("SELECT id FROM users WHERE email = 'fw@it.test'", Long.class);
        org.junit.jupiter.api.Assertions.assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("INSERT INTO accounts (user_id, currency, balance, status, version, created_at, "
                        + "updated_at) VALUES (?, 'XAF', -1, 'ACTIVE', 0, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                        userId));
    }
}
