package com.readyroad.readyroadbackend.integration;

import com.readyroad.readyroadbackend.ReadyroadApplication;
import com.readyroad.readyroadbackend.domain.repository.UserRepository;
import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import com.readyroad.readyroadbackend.testsupport.TestUsers;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.Container.ExecResult;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A new installation from an empty database, then the backup and restore that
 * production relies on: a custom-format dump of the {@code readyroad} schema
 * (deploy/hostinger/backup) restored as docs/infrastructure/backup-and-restore.md
 * describes.
 */
class InstallAndRestoreIntegrationTest {

    private static final String SCHEMA = "readyroad";
    private static final String DUMP = "/tmp/rijvia.dump";

    private static final Map<String, String> CONTENT = Map.of(
            "active road signs", "SELECT COUNT(*) FROM road_signs WHERE is_active",
            "sign questions", "SELECT COUNT(*) FROM sign_questions",
            "sign exams", "SELECT COUNT(*) FROM sign_exams",
            "theory questions", "SELECT COUNT(*) FROM quiz_questions",
            "theory options", "SELECT COUNT(*) FROM quiz_answer_options",
            "duplicate sign codes",
            "SELECT COUNT(*) FROM (SELECT sign_code FROM road_signs GROUP BY sign_code HAVING COUNT(*) > 1) d");

    private static final Map<String, Long> EXPECTED_CONTENT = Map.of(
            "active road signs", 184L,
            "sign questions", 1472L,
            "sign exams", 184L,
            "theory questions", 50L,
            "theory options", 131L,
            "duplicate sign codes", 0L);

    @Test
    @DisplayName("A new installation can be backed up and restored without losing anything")
    void installBackUpAndRestore() throws Exception {
        String installed = PostgresTestDatabase.createDatabase();

        int migrations;
        try (ConfigurableApplicationContext app = start(installed)) {
            migrations = assertMigrated(app);
            assertThat(content(app)).isEqualTo(EXPECTED_CONTENT);
        }

        // A restart on the same data changes nothing.
        try (ConfigurableApplicationContext app = start(installed)) {
            assertThat(assertMigrated(app)).isEqualTo(migrations);
            assertThat(content(app)).isEqualTo(EXPECTED_CONTENT);
            TestUsers.create(app.getBean(UserRepository.class));
        }

        Map<String, Long> rows = rowCounts(installed);
        Map<String, Long> structure = structure(installed);

        run("pg_dump", "-U", user(), "-d", name(installed), "--format", "custom", "--compress", "6",
                "--schema", SCHEMA, "--no-owner", "--no-privileges", "-f", DUMP);
        String restored = PostgresTestDatabase.createDatabase();
        run("pg_restore", "-U", user(), "-d", name(restored), "--clean", "--if-exists",
                "--no-owner", "--no-acl", "--exit-on-error", DUMP);

        assertThat(rowCounts(restored)).containsExactlyEntriesOf(rows);
        assertThat(structure(restored)).isEqualTo(structure);

        // The application accepts the restored database and can keep writing to it.
        try (ConfigurableApplicationContext app = start(restored)) {
            assertThat(assertMigrated(app)).isEqualTo(migrations);
            assertThat(content(app)).isEqualTo(EXPECTED_CONTENT);
            assertThat(TestUsers.create(app.getBean(UserRepository.class))).isPositive();
        }
    }

    private static ConfigurableApplicationContext start(String url) {
        String user = user();
        String password = PostgresTestDatabase.container().getPassword();
        return new SpringApplicationBuilder(ReadyroadApplication.class)
                .web(WebApplicationType.NONE)
                .run("--POSTGRES_SCHEMA=" + SCHEMA,
                        "--spring.datasource.url=" + url + "?currentSchema=" + SCHEMA,
                        "--spring.flyway.url=" + url + "?currentSchema=" + SCHEMA,
                        "--spring.flyway.locations=classpath:db/migration-postgresql",
                        "--spring.flyway.enabled=true",
                        "--spring.jpa.hibernate.ddl-auto=validate",
                        "--spring.datasource.username=" + user,
                        "--spring.datasource.password=" + password,
                        "--spring.flyway.user=" + user,
                        "--spring.flyway.password=" + password,
                        "--jwt.secret-key=cmVhZHlyb2FkLXRlc3Qtb25seS1qd3Qtc2VjcmV0LW5vdC1mb3ItcHJvZHVjdGlvbi0yMDI2",
                        "--readyroad.admin.default-password=Restore-Test-Only-2026!",
                        "--readyroad.marketing.enabled=false",
                        "--spring.jmx.enabled=false");
    }

    private static int assertMigrated(ConfigurableApplicationContext app) {
        Flyway flyway = app.getBean(Flyway.class);
        assertThat(flyway.info().pending()).isEmpty();
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
        return flyway.info().applied().length;
    }

    private static Map<String, Long> content(ConfigurableApplicationContext app) {
        JdbcTemplate jdbc = app.getBean(JdbcTemplate.class);
        Map<String, Long> counts = new LinkedHashMap<>();
        CONTENT.forEach((label, sql) -> counts.put(label, jdbc.queryForObject(sql, Long.class)));
        return counts;
    }

    /** Exact row count of every table in the application schema. */
    private static Map<String, Long> rowCounts(String url) throws SQLException {
        return query(url, """
                SELECT table_name,
                       (xpath('/row/c/text()', query_to_xml(
                           format('SELECT COUNT(*) AS c FROM %I.%I', table_schema, table_name),
                           false, true, '')))[1]::text::bigint
                FROM information_schema.tables
                WHERE table_schema = 'readyroad' AND table_type = 'BASE TABLE'
                ORDER BY table_name
                """);
    }

    private static Map<String, Long> structure(String url) throws SQLException {
        return query(url, """
                SELECT 'constraints', COUNT(*) FROM pg_constraint c
                    JOIN pg_namespace n ON n.oid = c.connamespace WHERE n.nspname = 'readyroad'
                UNION ALL SELECT 'indexes', COUNT(*) FROM pg_indexes WHERE schemaname = 'readyroad'
                UNION ALL SELECT 'sequences', COUNT(*) FROM pg_sequences WHERE schemaname = 'readyroad'
                UNION ALL SELECT 'triggers', COUNT(*) FROM information_schema.triggers
                    WHERE trigger_schema = 'readyroad'
                UNION ALL SELECT 'functions', COUNT(*) FROM pg_proc p
                    JOIN pg_namespace n ON n.oid = p.pronamespace WHERE n.nspname = 'readyroad'
                """);
    }

    private static Map<String, Long> query(String url, String sql) throws SQLException {
        Map<String, Long> result = new LinkedHashMap<>();
        try (Connection connection = DriverManager.getConnection(
                url, user(), PostgresTestDatabase.container().getPassword());
                Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                result.put(rows.getString(1), rows.getLong(2));
            }
        }
        assertThat(result).isNotEmpty();
        return result;
    }

    /** Runs a PostgreSQL client tool inside the throwaway test container. */
    private static void run(String... command) throws IOException, InterruptedException {
        ExecResult result = PostgresTestDatabase.container().execInContainer(command);
        assertThat(result.getExitCode()).as(result.getStderr()).isZero();
    }

    private static String user() {
        return PostgresTestDatabase.container().getUsername();
    }

    private static String name(String url) {
        return url.substring(url.lastIndexOf('/') + 1);
    }
}
