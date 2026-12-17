package com.readyroad.readyroadbackend.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

@Testcontainers
class FlywayCustomSchemaCompatibilityIntegrationTest {

    private static final String APP_USER = "readyroad_app";
    private static final String APP_PASSWORD = "ReadyRoad-Test-Only-2026!";
    private static final String APP_SCHEMA = "readyroad";

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6-alpine");

    @Test
    void migratesHistoricalV59SafelyOnRestrictedCustomSchema() throws Exception {
        prepareRestrictedApplicationRole();
        String appJdbcUrl = withCurrentSchema(POSTGRES.getJdbcUrl(), APP_SCHEMA);

        flyway(appJdbcUrl, "58").migrate();

        try (Connection app = appConnection(appJdbcUrl)) {
            assertThat(queryBoolean(
                    app,
                    "SELECT has_schema_privilege(current_user, 'public', 'CREATE')"))
                    .isFalse();
            assertThat(queryString(app, """
                    SELECT n.nspname
                    FROM pg_proc p
                    JOIN pg_namespace n ON n.oid = p.pronamespace
                    WHERE p.proname = 'protect_article_version_history'
                    """))
                    .isEqualTo(APP_SCHEMA);
        }

        grantTemporaryPublicCreate();
        flyway(appJdbcUrl, "68").migrate();
        preparePostV68CutoverFixtures(appJdbcUrl);
        flyway(appJdbcUrl, null).migrate();
        revokeTemporaryPublicCreate();

        try (Connection app = appConnection(appJdbcUrl)) {
            assertThat(queryInt(app, """
                    SELECT checksum
                    FROM flyway_schema_history
                    WHERE version = '59'
                    """))
                    .isEqualTo(-1541034669);
            assertThat(queryString(app, """
                    SELECT string_agg(version, ',' ORDER BY installed_rank)
                    FROM flyway_schema_history
                    WHERE version IN ('59', '60', '61', '62')
                    """))
                    .isEqualTo("59,60,61,62");
            assertThat(queryBoolean(
                    app,
                    "SELECT has_schema_privilege(current_user, 'public', 'CREATE')"))
                    .isFalse();
            assertThat(queryBoolean(
                    app,
                    "SELECT to_regprocedure('public.protect_article_version_history()') IS NULL"))
                    .isTrue();
            assertThat(queryInt(app, """
                    SELECT count(*)
                    FROM lesson_media_assets
                    WHERE storage_provider = 'OBJECT_STORAGE'
                    """))
                    .isEqualTo(54);
            assertThat(queryInt(app, """
                    SELECT count(*)
                    FROM article_image_assets
                    WHERE original_storage_path LIKE 'originals/articles/%'
                    """))
                    .isEqualTo(8);
            assertThat(queryInt(app, """
                    SELECT count(*)
                    FROM road_signs
                    WHERE sign_code IN ('A39', 'D3a', 'D3b')
                    """))
                    .isEqualTo(3);
            // V87: "bebouwde kom" has one Arabic term and the woonwijk/woonerf texts no longer borrow it.
            assertThat(queryString(app, """
                    SELECT string_agg(rule_code, ',' ORDER BY rule_code)
                    FROM traffic_rules
                    WHERE content_ar ~ 'المنطقة المبنية|المناطق المبنية|المناطق السكنية|داخل المنطقة السكنية'
                    """))
                    .isEqualTo("RULE_0019,RULE_0096,RULE_0179");
            assertThat(queryString(app, "SELECT content_ar FROM traffic_rules WHERE rule_code = 'RULE_0131'"))
                    .contains("ومناطق المعيشة المشتركة (woonerf)", "معظم التقاطعات في الأحياء السكنية");
            // V88: regional speed limits in all four languages, and no stray markup.
            assertThat(queryBoolean(app, """
                    SELECT content_nl LIKE '%Waals Gewest: 90 km/u%' AND content_ar LIKE '%والونيا: 90%'
                       AND content_en LIKE '%Walloon Region: 90 km/h%' AND content_fr LIKE '%Région wallonne : 90 km/h%'
                    FROM traffic_rules WHERE rule_code = 'RULE_0019'
                    """))
                    .isTrue();
            assertThat(queryString(app, "SELECT content_nl FROM traffic_rules WHERE rule_code = 'RULE_0131'"))
                    .contains("rotondes").doesNotContain("</");
            // V89: speeding sanctions without licence points, in all four languages.
            assertThat(queryBoolean(app, """
                    SELECT content_nl LIKE '%€12 per extra km/u%' AND content_en LIKE '%€12 for each%'
                       AND content_fr LIKE '%12 € par km/h%' AND content_ar LIKE '%12 يورو%'
                       AND (content_nl || content_en || content_fr || content_ar) !~* 'punt|point|نقطة|نقاط'
                       AND title_ar = 'تجاوز السرعة'
                    FROM traffic_rules WHERE rule_code = 'RULE_0179'
                    """))
                    .isTrue();
            // V90: rewritten rules carry the verified amounts and no licence points.
            assertThat(queryString(app, """
                    SELECT count(*)::text FROM traffic_rules
                    WHERE rule_code IN ('RULE_0008','RULE_0078','RULE_0080','RULE_0114','RULE_0119','RULE_0121','RULE_0154','RULE_0161','RULE_0175','RULE_0178','RULE_0180','RULE_0181','RULE_0182','RULE_0183','RULE_0184','RULE_0185','RULE_0188','RULE_0206','RULE_0207')
                      AND (content_nl || content_en || content_fr || content_ar) !~* '12 punten|12 points|puntenaftrek|points deduction|نقاط الرخصة|خصم نقاط|punten aftrek'
                      -- every rewritten text is multi-line; the replaced ones were single lines
                      AND position(E'\\n• ' in content_nl) > 0 AND position(E'\\n• ' in content_en) > 0
                      AND position(E'\\n• ' in content_fr) > 0 AND position(E'\\n• ' in content_ar) > 0
                    """))
                    .isEqualTo("19");
            assertThat(queryBoolean(app, """
                    SELECT content_nl LIKE '%€191%' AND content_en LIKE '%€191%'
                       AND content_fr LIKE '%191 €%' AND content_ar LIKE '%191 يورو%'
                    FROM traffic_rules WHERE rule_code = 'RULE_0180'
                    """))
                    .isTrue();
            assertThat(queryString(app, """
                    SELECT title_en FROM traffic_rules WHERE rule_code = 'RULE_0185'
                    """))
                    .isEqualTo("Your driving licence: bans and exams");
            // V91: all nine corrections landed on the V90 texts.
            assertThat(queryString(app, """
                    SELECT count(*)::text FROM traffic_rules WHERE
                       (rule_code = 'RULE_0114' AND content_en LIKE '%an animal-drawn vehicle%')
                    OR (rule_code = 'RULE_0184' AND content_nl LIKE '%200 m%' AND content_en LIKE '%200 m%'
                        AND content_fr LIKE '%200 m%' AND content_ar LIKE '%200 م%')
                    OR (rule_code = 'RULE_0175' AND content_nl || content_en || content_fr || content_ar NOT LIKE '%179%')
                    """))
                    .isEqualTo("3");
            // V92: no rule gives new drivers a 0.2 limit; professionals keep it.
            assertThat(queryString(app, """
                    SELECT count(*)::text FROM traffic_rules
                    WHERE rule_code IN ('RULE_0006','RULE_0032','RULE_0068','RULE_0171')
                      AND (content_nl || content_en || content_fr || content_ar) ~
                          '0,2 voor starters|0\\.2 for starters|0,2 pour les entrées|0\\.2 للمبتدئين|beginnende bestuurders: 0,2|novice drivers: 0\\.2|<2 |أقل من سنتين|لكل ميل: |alcohollimiet \\(0,2|alcohol limit \\(0\\.2|limitée \\(0,2|للكحول \\(0\\.2'
                    """))
                    .isEqualTo("0");
            assertThat(queryBoolean(app, """
                    SELECT content_nl LIKE '%0,09 mg/l%' AND content_en LIKE '%0.09 mg/l%'
                       AND content_fr LIKE '%0,09 mg/l%' AND content_ar LIKE '%0.09 ملغ/ل%'
                    FROM traffic_rules WHERE rule_code = 'RULE_0171'
                    """))
                    .isTrue();
            assertThat(queryString(app, """
                    SELECT pg_get_functiondef('readyroad.protect_article_version_history()'::regprocedure)
                    """))
                    .contains("rijvia.allow_article_version_delete");
            assertThat(queryString(app, """
                    SELECT fn.nspname
                    FROM pg_trigger t
                    JOIN pg_class c ON c.oid = t.tgrelid
                    JOIN pg_proc p ON p.oid = t.tgfoid
                    JOIN pg_namespace fn ON fn.oid = p.pronamespace
                    WHERE NOT t.tgisinternal
                      AND c.relname = 'article_versions'
                      AND t.tgname = 'trg_protect_article_version_history'
                    """))
                    .isEqualTo(APP_SCHEMA);

            long versionId = insertVersionFixture(app);
            SQLException blockedDelete = assertThrows(SQLException.class, () -> deleteVersion(app, versionId));
            assertThat(blockedDelete.getSQLState()).isEqualTo("23503");
            assertThat(countVersion(app, versionId)).isOne();

            app.setAutoCommit(false);
            try {
                try (Statement statement = app.createStatement()) {
                    statement.execute("SET LOCAL rijvia.allow_article_version_delete = 'on'");
                }
                assertThat(deleteVersion(app, versionId)).isOne();
                app.commit();
            } catch (Exception exception) {
                app.rollback();
                throw exception;
            } finally {
                app.setAutoCommit(true);
            }
            assertThat(countVersion(app, versionId)).isZero();
        }
    }

    private static void preparePostV68CutoverFixtures(String appJdbcUrl) throws SQLException {
        try (Connection app = appConnection(appJdbcUrl)) {
            long lessonId;
            try (PreparedStatement statement = app.prepareStatement("""
                    INSERT INTO lessons (
                        lesson_code, title_nl, title_en, title_fr, title_ar,
                        description_nl, description_en, description_fr, description_ar
                    ) VALUES ('compatibility-lesson', 'Compatibiliteit', 'Compatibility',
                              'Compatibilité', 'توافق', 'Test', 'Test', 'Test', 'اختبار')
                    RETURNING id
                    """)) {
                try (ResultSet result = statement.executeQuery()) {
                    assertThat(result.next()).isTrue();
                    lessonId = result.getLong(1);
                }
            }

            try (PreparedStatement statement = app.prepareStatement("""
                    INSERT INTO lesson_media_assets (
                        lesson_id, storage_key, storage_provider, original_filename,
                        mime_type, size_bytes, width, height, status
                    )
                    SELECT ?, 'lessons/compatibility/' || n || '.png', 'LOCAL',
                           'compatibility-' || n || '.png', 'image/png', 1, 1600, 900, 'ACTIVE'
                    FROM generate_series(1, 54) AS media(n)
                    """)) {
                statement.setLong(1, lessonId);
                assertThat(statement.executeUpdate()).isEqualTo(54);
            }

            long articleTopicId = queryLong(app, """
                    SELECT id
                    FROM article_topics
                    ORDER BY id
                    OFFSET 1
                    LIMIT 1
                    """);
            long articleId;
            try (PreparedStatement statement = app.prepareStatement("""
                    INSERT INTO articles (
                        article_topic_id, canonical_key, lifecycle_state, canonical_language
                    ) VALUES (?, 'compatibility-media-article', 'IDEA', 'EN')
                    RETURNING id
                    """)) {
                statement.setLong(1, articleTopicId);
                try (ResultSet result = statement.executeQuery()) {
                    assertThat(result.next()).isTrue();
                    articleId = result.getLong(1);
                }
            }

            try (PreparedStatement statement = app.prepareStatement("""
                    INSERT INTO article_image_assets (
                        article_id, storage_key, content_sha256, original_storage_path,
                        original_file_name, original_content_type, original_width,
                        original_height, status, created_by
                    )
                    SELECT ?, 'compatibility-image-' || n,
                           lpad(to_hex(n), 64, '0'),
                           'archive/compatibility-' || n || '.png',
                           'compatibility-' || n || '.png', 'image/png', 1600, 900,
                           CASE WHEN n = 1 THEN 'APPROVED' ELSE 'PENDING' END,
                           'test'
                    FROM generate_series(1, 8) AS image(n)
                    """)) {
                statement.setLong(1, articleId);
                assertThat(statement.executeUpdate()).isEqualTo(8);
            }

            try (Statement statement = app.createStatement()) {
                assertThat(statement.executeUpdate("""
                        INSERT INTO road_signs (
                            sign_code, normalized_sign_code, category, image_path
                        ) VALUES
                            ('A39', 'A39', 'DANGER', ''),
                            ('D3a', 'D3a', 'MANDATORY', ''),
                            ('D3b', 'D3b', 'MANDATORY', '')
                        """))
                        .isEqualTo(3);
            }
        }
    }

    private static Flyway flyway(String appJdbcUrl, String target) {
        FluentConfiguration configuration = Flyway.configure()
                .dataSource(appJdbcUrl, APP_USER, APP_PASSWORD)
                .locations("classpath:db/migration-postgresql")
                .schemas(APP_SCHEMA)
                .defaultSchema(APP_SCHEMA)
                .createSchemas(false)
                .validateOnMigrate(true);
        if (target != null) {
            configuration.target(MigrationVersion.fromVersion(target));
        }
        return configuration.load();
    }

    private static void prepareRestrictedApplicationRole() throws SQLException {
        try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
            statement.execute("CREATE ROLE readyroad_app LOGIN PASSWORD 'ReadyRoad-Test-Only-2026!'");
            statement.execute("REVOKE CREATE ON SCHEMA public FROM PUBLIC");
            statement.execute("CREATE SCHEMA readyroad AUTHORIZATION readyroad_app");
            statement.execute("GRANT USAGE ON SCHEMA public TO readyroad_app");
        }
    }

    private static void grantTemporaryPublicCreate() throws SQLException {
        try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
            statement.execute("GRANT CREATE ON SCHEMA public TO readyroad_app");
        }
    }

    private static void revokeTemporaryPublicCreate() throws SQLException {
        try (Connection admin = adminConnection(); Statement statement = admin.createStatement()) {
            statement.execute("REVOKE CREATE ON SCHEMA public FROM readyroad_app");
        }
    }

    private static long insertVersionFixture(Connection app) throws SQLException {
        long topicId;
        try (Statement statement = app.createStatement();
             ResultSet result = statement.executeQuery("SELECT id FROM article_topics ORDER BY id LIMIT 1")) {
            assertThat(result.next()).isTrue();
            topicId = result.getLong(1);
        }

        long articleId;
        try (PreparedStatement statement = app.prepareStatement("""
                INSERT INTO articles (
                    article_topic_id, canonical_key, lifecycle_state, canonical_language
                ) VALUES (?, 'custom-schema-compatibility', 'IDEA', 'EN')
                RETURNING id
                """)) {
            statement.setLong(1, topicId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                articleId = result.getLong(1);
            }
        }

        try (PreparedStatement statement = app.prepareStatement("""
                INSERT INTO article_versions (
                    article_id, version_number, language, title, slug, summary, body,
                    status, is_current, created_by
                ) VALUES (?, 1, 'EN', 'Compatibility test', 'compatibility-test',
                          'Compatibility summary', 'Compatibility body', 'DRAFT', TRUE, 'test')
                RETURNING id
                """)) {
            statement.setLong(1, articleId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getLong(1);
            }
        }
    }

    private static int deleteVersion(Connection app, long versionId) throws SQLException {
        try (PreparedStatement statement = app.prepareStatement("DELETE FROM article_versions WHERE id = ?")) {
            statement.setLong(1, versionId);
            return statement.executeUpdate();
        }
    }

    private static int countVersion(Connection app, long versionId) throws SQLException {
        try (PreparedStatement statement = app.prepareStatement(
                "SELECT count(*) FROM article_versions WHERE id = ?")) {
            statement.setLong(1, versionId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getInt(1);
            }
        }
    }

    private static boolean queryBoolean(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getBoolean(1);
        }
    }

    private static int queryInt(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getInt(1);
        }
    }

    private static long queryLong(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getLong(1);
        }
    }

    private static String queryString(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement(); ResultSet result = statement.executeQuery(sql)) {
            assertThat(result.next()).isTrue();
            return result.getString(1);
        }
    }

    private static Connection adminConnection() throws SQLException {
        return DriverManager.getConnection(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    private static Connection appConnection(String appJdbcUrl) throws SQLException {
        return DriverManager.getConnection(appJdbcUrl, APP_USER, APP_PASSWORD);
    }

    private static String withCurrentSchema(String jdbcUrl, String schema) {
        return jdbcUrl + (jdbcUrl.contains("?") ? "&" : "?") + "currentSchema=" + schema;
    }
}
