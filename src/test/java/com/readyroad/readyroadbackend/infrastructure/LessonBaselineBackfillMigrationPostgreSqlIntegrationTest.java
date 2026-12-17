package com.readyroad.readyroadbackend.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
class LessonBaselineBackfillMigrationPostgreSqlIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6-alpine");

    @Test
    void backfillsOnlyLessonsWithoutAVersionAndLeavesExistingHistoryUntouched() throws Exception {
        flyway("80").migrate();
        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            statement.execute("""
                    -- Production state: lessons created after V68 by the importer have no version.
                    INSERT INTO lessons (lesson_code, title_en, title_nl, title_fr, title_ar)
                    SELECT 'les-' || n, 'Lesson ' || n, 'Les ' || n, 'Leçon ' || n, 'درس ' || n
                    FROM generate_series(0, 31) AS lesson(n);
                    INSERT INTO lesson_pages (lesson_id, page_number, title_nl, title_en, title_fr, title_ar,
                                              content_en)
                    SELECT id, 1, 'Titel', 'Title', 'Titre', 'عنوان', 'Body'
                    FROM lessons WHERE lesson_code IN ('les-30', 'les-31');
                    INSERT INTO lesson_pages (lesson_id, page_number, title_nl, title_en, title_fr, title_ar)
                    SELECT id, 2, 'Titel 2', 'Title 2', 'Titre 2', 'عنوان 2'
                    FROM lessons WHERE lesson_code = 'les-31';
                    -- One lesson already has a CMS-published version that must stay as it is.
                    INSERT INTO lesson_versions (lesson_id, version_number, document, source, change_note)
                    SELECT id, 1, '{"kept": true}'::jsonb, 'CMS', 'existing history'
                    FROM lessons WHERE lesson_code = 'les-0';
                    """);
            assertThat(count(statement, """
                    SELECT count(*) FROM lessons l
                    WHERE NOT EXISTS (SELECT 1 FROM lesson_versions v WHERE v.lesson_id = l.id)
                    """)).isEqualTo(31);
        }

        assertThat(flyway("81").migrate().migrationsExecuted).isEqualTo(1);

        try (Connection connection = connection(); Statement statement = connection.createStatement()) {
            assertThat(count(statement, "SELECT count(*) FROM lesson_versions")).isEqualTo(32);
            assertThat(count(statement, """
                    SELECT count(*) FROM lessons l
                    WHERE NOT EXISTS (SELECT 1 FROM lesson_versions v WHERE v.lesson_id = l.id)
                    """)).isZero();

            // The existing history row is neither replaced nor rewritten.
            assertThat(count(statement, """
                    SELECT count(*) FROM lesson_versions v JOIN lessons l ON l.id = v.lesson_id
                    WHERE l.lesson_code = 'les-0' AND v.source = 'CMS'
                      AND v.document = '{"kept": true}'::jsonb AND v.change_note = 'existing history'
                    """)).isEqualTo(1);

            assertThat(count(statement,
                    "SELECT count(*) FROM lesson_versions WHERE source = 'BASELINE'")).isEqualTo(31);

            assertThat(count(statement, """
                    SELECT count(*) FROM lesson_versions v JOIN lessons l ON l.id = v.lesson_id
                    WHERE l.lesson_code = 'les-31' AND v.version_number = 1
                      AND v.document -> 'lesson' ->> 'lessonCode' = 'les-31'
                      AND v.document -> 'lesson' -> 'title' ->> 'en' = 'Lesson 31'
                      AND jsonb_array_length(v.document -> 'pages') = 2
                      AND v.document -> 'pages' -> 0 ->> 'pageNumber' = '1'
                      AND v.document -> 'pages' -> 0 -> 'content' ->> 'en' = 'Body'
                      AND jsonb_typeof(v.document -> 'pages' -> 0 -> 'imageAssetId') = 'null'
                      AND NOT (v.document -> 'pages' -> 0 ? 'bulletPointsRaw')
                      AND v.document -> 'structuredSections' = '[]'::jsonb
                      AND v.document -> 'media' = '[]'::jsonb
                      AND v.document -> 'categoryLinks' = '[]'::jsonb
                    """)).isEqualTo(1);

            // A lesson without pages still gets a valid document with an empty page list.
            assertThat(count(statement, """
                    SELECT count(*) FROM lesson_versions v JOIN lessons l ON l.id = v.lesson_id
                    WHERE l.lesson_code = 'les-5' AND v.document -> 'pages' = '[]'::jsonb
                    """)).isEqualTo(1);

            // Re-running the migration SQL is a no-op.
            String migration = new ClassPathResource(
                    "db/migration-postgresql/V81__Backfill_Missing_Lesson_Baseline_Versions.sql")
                    .getContentAsString(StandardCharsets.UTF_8);
            statement.execute(migration);
            assertThat(count(statement, "SELECT count(*) FROM lesson_versions")).isEqualTo(32);
        }

        assertThat(flyway("81").migrate().migrationsExecuted).isZero();
    }

    private static Flyway flyway(String target) {
        return Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(),
                POSTGRES.getPassword()).schemas("readyroad").defaultSchema("readyroad")
                .locations("classpath:db/migration-postgresql").target(target).load();
    }

    private static Connection connection() throws Exception {
        Connection connection = DriverManager.getConnection(POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(), POSTGRES.getPassword());
        connection.setSchema("readyroad");
        return connection;
    }

    private static long count(Statement statement, String sql) throws Exception {
        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }
}
