package com.readyroad.readyroadbackend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.readyroad.readyroadbackend.dto.response.LessonImportResult;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.LoggerFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.AopTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

/**
 * LES-5 content-release rehearsal. Opt-in only: it needs offline local files and
 * never touches the running application database.
 *
 * <p>It restores an offline pg_dump copy of the owner's local database into a
 * disposable Testcontainers PostgreSQL, reproduces the real LES-5 drift (live rows
 * newer than the only BASELINE version) and drives the existing service methods
 * {@link AdminLessonService#reconcileContentRelease} and
 * {@link AdminLessonService#publishContentRelease}. No SQL writes publish content;
 * the only direct SQL writes are test fixtures (failure trigger, a throw-away editor).
 *
 * <p>Environment: RIJVIA_LES5_DUMP (pg_dump -Fc file), RIJVIA_LES5_RELEASE (reviewed
 * release JSON), RIJVIA_LES5_SEED (LES-5-only canonical seed preview, optional),
 * RIJVIA_LES5_ORIGINAL (original JSON, optional), RIJVIA_LES5_EVIDENCE (output file, optional).
 */
@Testcontainers
@EnabledIfEnvironmentVariable(named = "RIJVIA_LES5_DUMP", matches = ".+")
class Les5ContentReleaseRehearsalIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6-alpine");

    private static final long LESSON_ID = 6L;
    private static final List<String> LANGS = List.of("nl", "fr", "en", "ar");
    private static final List<Long> PAGE_IDS = List.of(8690L, 8691L, 8692L, 8693L);
    private static final List<Long> IMAGE_IDS = List.of(33L, 34L, 35L, 36L);

    private final List<String> evidence = new ArrayList<>();

    private static String jdbcUrl(String databaseName) {
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName() + "?", "/" + databaseName + "?");
        return url + (url.contains("?") ? "&" : "?") + "currentSchema=readyroad";
    }

    private static ConfigurableApplicationContext startContext(String databaseName, boolean syncOnStartup) {
        String url = jdbcUrl(databaseName);
        return new SpringApplicationBuilder(LessonBootstrapPostgreSqlIntegrationTest.Config.class)
                .profiles("postgresql")
                .web(WebApplicationType.NONE)
                .initializers(context -> TestPropertyValues.of(
                        "spring.datasource.url=" + url,
                        "spring.datasource.driver-class-name=org.postgresql.Driver",
                        "spring.datasource.username=" + POSTGRES.getUsername(),
                        "spring.datasource.password=" + POSTGRES.getPassword(),
                        "spring.flyway.url=" + url,
                        "spring.flyway.user=" + POSTGRES.getUsername(),
                        "spring.flyway.password=" + POSTGRES.getPassword(),
                        "spring.flyway.default-schema=readyroad",
                        "spring.flyway.schemas=readyroad",
                        "spring.flyway.locations=classpath:db/migration-postgresql",
                        "spring.jpa.properties.hibernate.default_schema=readyroad",
                        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
                        "app.lessons.sync-on-startup=" + syncOnStartup).applyTo(context.getEnvironment()))
                .run();
    }

    private void ev(String line) {
        evidence.add(line);
        System.out.println("LES5-REHEARSAL " + line);
    }

    private static String sha256(Path file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }

    private static String text(JdbcTemplate sql, String query, Object... args) {
        return sql.queryForObject(query, String.class, args);
    }

    private static long count(JdbcTemplate sql, String query, Object... args) {
        return sql.queryForObject(query, Long.class, args);
    }

    /** Snapshots of everything a LES-5 release must leave alone. */
    private static Map<String, String> protectedSnapshot(JdbcTemplate sql) {
        var q = new java.util.LinkedHashMap<String, String>();
        q.put("otherLessons", "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM lessons t WHERE id<>6");
        q.put("otherPages", "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM lesson_pages t WHERE lesson_id<>6");
        q.put("otherVersions", "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM lesson_versions t WHERE lesson_id<>6");
        q.put("allMedia", "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM lesson_media_assets t");
        q.put("progress", "SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY id),'[]'::jsonb)::text FROM user_lesson_progress t");
        q.put("categories", "SELECT coalesce(jsonb_agg(to_jsonb(t) ORDER BY 1),'[]'::jsonb)::text FROM lesson_categories t");
        q.put("les5Identity", """
                SELECT jsonb_build_object('lesson', jsonb_build_object('id',l.id,'code',l.lesson_code,
                  'order',l.display_order,'minutes',l.estimated_minutes,'icon',l.icon,'active',l.is_active),
                  'pages',(SELECT jsonb_agg(jsonb_build_array(p.id,p.page_number,p.image_asset_id) ORDER BY p.page_number)
                           FROM lesson_pages p WHERE p.lesson_id=l.id))::text FROM lessons l WHERE l.id=6
                """);
        var out = new java.util.LinkedHashMap<String, String>();
        q.forEach((name, query) -> out.put(name, sql.queryForObject(query, String.class)));
        return out;
    }

    private static String les5Live(JdbcTemplate sql) {
        return text(sql, """
                SELECT jsonb_build_object('lesson',to_jsonb(l),'pages',
                  (SELECT jsonb_agg(to_jsonb(p) ORDER BY p.page_number) FROM lesson_pages p WHERE p.lesson_id=l.id))::text
                FROM lessons l WHERE l.id=6
                """);
    }

    private static String versionRows(JdbcTemplate sql, String filter) {
        return text(sql, "SELECT jsonb_agg(to_jsonb(v) ORDER BY version_number)::text FROM lesson_versions v "
                + "WHERE lesson_id=6 " + filter);
    }

    /** Lesson + pages projection of the live rows, exactly as reconcileContentRelease expects. */
    private static ObjectNode liveProjection(JdbcTemplate sql, ObjectMapper mapper) {
        var raw = sql.queryForMap("SELECT * FROM lessons WHERE id=?", LESSON_ID);
        ObjectNode live = mapper.createObjectNode();
        ObjectNode lesson = live.putObject("lesson");
        lesson.set("lessonCode", mapper.valueToTree(raw.get("lesson_code")));
        lesson.set("icon", mapper.valueToTree(raw.get("icon")));
        lesson.set("displayOrder", mapper.valueToTree(raw.get("display_order")));
        lesson.set("estimatedMinutes", mapper.valueToTree(raw.get("estimated_minutes")));
        lesson.set("isActive", mapper.valueToTree(raw.get("is_active")));
        for (String field : List.of("title", "description")) {
            ObjectNode localized = lesson.putObject(field);
            for (String language : List.of("ar", "nl", "fr", "en")) {
                localized.set(language, mapper.valueToTree(raw.get(field + "_" + language)));
            }
        }
        ArrayNode pages = live.putArray("pages");
        for (var rawPage : sql.queryForList("SELECT * FROM lesson_pages WHERE lesson_id=? ORDER BY page_number", LESSON_ID)) {
            ObjectNode page = pages.addObject();
            page.set("pageId", mapper.valueToTree(rawPage.get("id")));
            page.set("pageNumber", mapper.valueToTree(rawPage.get("page_number")));
            page.set("imageAssetId", mapper.valueToTree(rawPage.get("image_asset_id")));
            for (String field : List.of("title", "content")) {
                ObjectNode localized = page.putObject(field);
                for (String language : List.of("ar", "nl", "fr", "en")) {
                    localized.set(language, mapper.valueToTree(rawPage.get(field + "_" + language)));
                }
            }
        }
        return live;
    }

    private static Map<String, Object> asMap(ObjectMapper mapper, JsonNode node) {
        return mapper.convertValue(node, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
    }

    /** Approved release document = current published document with only the reviewed text replaced. */
    private static ObjectNode approvedDocument(ObjectMapper mapper, Map<String, Object> publishedDocument, JsonNode release) {
        ObjectNode approved = mapper.valueToTree(publishedDocument);
        JsonNode lesson = release.path("lesson");
        for (String language : LANGS) {
            ((ObjectNode) approved.path("lesson").path("title")).put(language, lesson.path("title_" + language).textValue());
            ((ObjectNode) approved.path("lesson").path("description")).put(language,
                    lesson.path("description_" + language).textValue());
        }
        for (JsonNode releasePage : release.path("pages")) {
            JsonNode target = null;
            for (JsonNode candidate : approved.path("pages")) {
                if (candidate.path("pageNumber").asInt() == releasePage.path("page_number").asInt()) {
                    target = candidate;
                }
            }
            assertThat(target).as("page %s exists", releasePage.path("page_number")).isNotNull();
            for (String language : LANGS) {
                ((ObjectNode) target.path("title")).put(language, releasePage.path("title_" + language).textValue());
                ((ObjectNode) target.path("content")).put(language, releasePage.path("content_" + language).textValue());
            }
        }
        return approved;
    }

    private static LessonImportResult bootstrapWithSeed(ConfigurableApplicationContext context, Path seed) throws Exception {
        LessonImportService target = AopTestUtils.getUltimateTargetObject(context.getBean(LessonImportService.class));
        Class<?> modeType = Class.forName(LessonImportService.class.getName() + "$ImportMode");
        @SuppressWarnings({"unchecked", "rawtypes"})
        Object bootstrap = Enum.valueOf((Class<Enum>) modeType, "BOOTSTRAP");
        Method doImport = LessonImportService.class.getDeclaredMethod("doImport", InputStream.class, modeType, boolean.class);
        doImport.setAccessible(true);
        var tx = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
        return tx.execute(status -> {
            try (InputStream in = Files.newInputStream(seed)) {
                return (LessonImportResult) doImport.invoke(target, in, bootstrap, true);
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static String les5Item(LessonImportResult result) {
        return result.items().stream().filter(i -> "les-5".equals(i.lessonCode()))
                .map(i -> i.action() + ": " + i.detail()).findFirst().orElse("<absent>");
    }

    private static void assertConflict(Runnable action, String messagePart) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class, e -> {
            assertThat(e.getStatusCode().value()).isEqualTo(409);
            assertThat(e.getReason()).contains(messagePart);
        });
    }

    @Test
    void reconcileThenReleaseLes5OnRestoredLocalCopy() throws Exception {
        Path dump = Path.of(System.getenv("RIJVIA_LES5_DUMP"));
        Path releaseFile = Path.of(System.getenv("RIJVIA_LES5_RELEASE"));
        assertThat(Files.isRegularFile(dump)).isTrue();
        assertThat(Files.isRegularFile(releaseFile)).isTrue();
        String seedEnv = System.getenv("RIJVIA_LES5_SEED");
        String originalEnv = System.getenv("RIJVIA_LES5_ORIGINAL");
        ev("fixture dump sha256=" + sha256(dump));
        ev("fixture release sha256=" + sha256(releaseFile));

        String databaseName = "les5_rehearsal";
        JdbcTemplate admin0 = new JdbcTemplate(new DriverManagerDataSource(
                jdbcUrl(POSTGRES.getDatabaseName()), POSTGRES.getUsername(), POSTGRES.getPassword()));
        admin0.execute("CREATE ROLE readyroad_local NOLOGIN");
        admin0.execute("CREATE ROLE rijvia_local_readonly NOLOGIN");
        admin0.execute("CREATE DATABASE " + databaseName);
        POSTGRES.copyFileToContainer(MountableFile.forHostPath(dump.toAbsolutePath().toString()), "/tmp/les5.dump");
        var restore = POSTGRES.execInContainer("pg_restore", "-U", POSTGRES.getUsername(),
                "-d", databaseName, "--no-owner", "--no-acl", "--exit-on-error", "--single-transaction", "/tmp/les5.dump");
        assertThat(restore.getExitCode()).as("isolated pg_restore: %s", restore.getStderr()).isZero();

        ch.qos.logback.classic.Logger lessonLog =
                (ch.qos.logback.classic.Logger) LoggerFactory.getLogger(LessonService.class);
        ListAppender<ILoggingEvent> lessonLogs = new ListAppender<>();
        lessonLogs.start();

        try (ConfigurableApplicationContext ctx = startContext(databaseName, false)) {
            lessonLog.addAppender(lessonLogs);
            JdbcTemplate sql = ctx.getBean(JdbcTemplate.class);
            AdminLessonService admin = ctx.getBean(AdminLessonService.class);
            LessonService lessons = ctx.getBean(LessonService.class);
            LessonImportService importer = ctx.getBean(LessonImportService.class);
            ObjectMapper mapper = ctx.getBean(ObjectMapper.class);
            JsonNode release = mapper.readTree(Files.readAllBytes(releaseFile));
            assertThat(text(sql, "SELECT current_database()")).isEqualTo(databaseName);

            // ---- Before state and protected identities
            assertThat(count(sql, "SELECT count(*) FROM lessons")).isEqualTo(32);
            assertThat(text(sql, "SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank DESC LIMIT 1"))
                    .isEqualTo("83");
            assertThat(count(sql, "SELECT id FROM lessons WHERE lesson_code='les-5'")).isEqualTo(LESSON_ID);
            assertThat(sql.queryForList("SELECT id FROM lesson_pages WHERE lesson_id=? ORDER BY page_number", Long.class, LESSON_ID))
                    .isEqualTo(PAGE_IDS);
            assertThat(sql.queryForList("SELECT image_asset_id FROM lesson_pages WHERE lesson_id=? ORDER BY page_number",
                    Long.class, LESSON_ID)).isEqualTo(IMAGE_IDS);
            assertThat(count(sql, "SELECT count(*) FROM lesson_versions WHERE lesson_id=?", LESSON_ID)).isEqualTo(1);
            assertThat(text(sql, "SELECT source FROM lesson_versions WHERE lesson_id=? AND version_number=1", LESSON_ID))
                    .isEqualTo("BASELINE");
            assertThat(count(sql, "SELECT count(*) FROM lesson_drafts WHERE lesson_id=?", LESSON_ID)).isZero();
            for (JsonNode page : release.path("pages")) {
                int index = page.path("page_number").asInt() - 1;
                assertThat(page.path("id").asLong()).isEqualTo(PAGE_IDS.get(index));
                assertThat(page.path("image_asset_id").asLong()).isEqualTo(IMAGE_IDS.get(index));
            }
            assertThat(release.path("lesson").path("id").asLong()).isEqualTo(LESSON_ID);
            if (originalEnv != null && !originalEnv.isBlank()) {
                JsonNode original = mapper.readTree(Files.readAllBytes(Path.of(originalEnv)));
                for (String language : LANGS) {
                    assertThat(text(sql, "SELECT title_" + language + " FROM lessons WHERE id=?", LESSON_ID))
                            .isEqualTo(original.path("lesson").path("title_" + language).textValue());
                }
                ev("live rows equal the original JSON (titles checked)");
            }
            Map<String, String> before = protectedSnapshot(sql);
            String liveBefore = les5Live(sql);
            String v1Before = versionRows(sql, "AND version_number=1");
            ev("before: lessons=32 les5 lesson_id=6 pages=" + PAGE_IDS + " images=" + IMAGE_IDS + " versions=1 BASELINE drafts=0");
            ev("before: v1 row md5=" + text(sql, "SELECT md5(?)", v1Before));

            // ---- Scenario 1: detect historical drift; normal release rejected, nothing committed
            Map<String, Object> v1Doc = admin.getLesson("les-5").publishedDocument();
            ObjectNode approvedOnV1 = approvedDocument(mapper, v1Doc, release);
            var driftLogsBefore = lessonLogs.list.size();
            lessons.getLessonByIdOrCode("les-5");
            assertThat(lessonLogs.list.subList(driftLogsBefore, lessonLogs.list.size()))
                    .anyMatch(e -> e.getFormattedMessage().contains("differs from published version 1"));
            LessonImportResult driftScan = importer.bootstrapFromClasspath();
            assertThat(les5Item(driftScan)).startsWith("CONFLICT").contains("public content differs from published CMS version 1");
            ev("drift: LessonService warns 'differs from published version 1'; bootstrap scan les-5 = " + les5Item(driftScan));
            ev("drift: lessons with unresolved conflicts in the local copy = "
                    + driftScan.items().stream().filter(i -> "CONFLICT".equals(i.action())).map(i -> i.lessonCode()).toList());
            assertConflict(() -> admin.publishContentRelease("les-5", 1, v1Doc, asMap(mapper, approvedOnV1),
                    "LES-5 reviewed release"), "differs from current public content");
            assertThat(protectedSnapshot(sql)).isEqualTo(before);
            assertThat(les5Live(sql)).isEqualTo(liveBefore);
            assertThat(count(sql, "SELECT count(*) FROM lesson_versions WHERE lesson_id=?", LESSON_ID)).isEqualTo(1);
            ev("scenario drift: normal release rejected with 409 'differs from current public content'; no row changed, versions=1");

            // ---- Scenario 2: reconcile the current public content (v2)
            ObjectNode live = liveProjection(sql, mapper);
            ObjectNode approvedSeo = mapper.createObjectNode();
            LANGS.forEach(approvedSeo::putObject);
            String reconcileNote = "LES-5 reviewed reconciliation of live Oct-2026 content";
            // invalid attempts first
            ObjectNode staleLive = live.deepCopy();
            ((ObjectNode) staleLive.path("lesson").path("title")).put("nl", "Not the live title");
            assertConflict(() -> admin.reconcileContentRelease("les-5", 1, v1Doc, asMap(mapper, staleLive),
                    asMap(mapper, approvedSeo), reconcileNote), "changed before reconciliation");
            assertConflict(() -> admin.reconcileContentRelease("les-5", 2, v1Doc, asMap(mapper, live),
                    asMap(mapper, approvedSeo), reconcileNote), "version changed before reconciliation");
            assertThat(protectedSnapshot(sql)).isEqualTo(before);
            assertThat(count(sql, "SELECT count(*) FROM lesson_versions WHERE lesson_id=?", LESSON_ID)).isEqualTo(1);
            var reconciled = admin.reconcileContentRelease("les-5", 1, v1Doc, asMap(mapper, live),
                    asMap(mapper, approvedSeo), reconcileNote);
            assertThat(reconciled.versionNumber()).isEqualTo(2);
            assertThat(reconciled.source()).isEqualTo("CONTENT_RELEASE");
            assertThat(versionRows(sql, "AND version_number=1")).isEqualTo(v1Before);
            assertThat(protectedSnapshot(sql)).isEqualTo(before);
            assertThat(les5Live(sql)).isEqualTo(liveBefore);
            JsonNode v2 = mapper.readTree(text(sql, "SELECT document::text FROM lesson_versions WHERE lesson_id=? AND version_number=2", LESSON_ID));
            for (String language : LANGS) {
                assertThat(v2.path("lesson").path("title").path(language).textValue())
                        .isEqualTo(live.path("lesson").path("title").path(language).textValue());
                for (int i = 0; i < 4; i++) {
                    assertThat(v2.path("pages").get(i).path("content").path(language).textValue())
                            .isEqualTo(live.path("pages").get(i).path("content").path(language).textValue());
                    assertThat(v2.path("pages").get(i).path("pageId").asLong()).isEqualTo(PAGE_IDS.get(i));
                    assertThat(v2.path("pages").get(i).path("imageAssetId").asLong()).isEqualTo(IMAGE_IDS.get(i));
                }
            }
            // idempotent retry and different SEO
            assertThat(admin.reconcileContentRelease("les-5", 1, v1Doc, asMap(mapper, live),
                    asMap(mapper, approvedSeo), reconcileNote).id()).isEqualTo(reconciled.id());
            ObjectNode otherSeo = approvedSeo.deepCopy();
            ((ObjectNode) otherSeo.path("nl")).put("title", "Different SEO title");
            assertConflict(() -> admin.reconcileContentRelease("les-5", 1, v1Doc, asMap(mapper, live),
                    asMap(mapper, otherSeo), reconcileNote), "");
            assertThat(count(sql, "SELECT count(*) FROM lesson_versions WHERE lesson_id=?", LESSON_ID)).isEqualTo(2);
            long lessonLogsAfterV2 = lessonLogs.list.size();
            lessons.getLessonByIdOrCode("les-5");
            assertThat(lessonLogs.list.subList((int) lessonLogsAfterV2, lessonLogs.list.size()))
                    .noneMatch(e -> e.getFormattedMessage().contains("differs from published version"));
            ev("scenario reconcile: v2 CONTENT_RELEASE id=" + reconciled.id() + " exact current public content; v1 row byte-identical; live rows, other 31 lessons, media, progress, categories unchanged; retry returned same id; versions=2");
            ev("after reconcile: v1 row md5=" + text(sql, "SELECT md5(?)", versionRows(sql, "AND version_number=1"))
                    + " v2 document md5=" + text(sql, "SELECT md5(document::text) FROM lesson_versions WHERE lesson_id=? AND version_number=2", LESSON_ID));

            // ---- Scenario 3: reject invalid / stale publication, no partial publication
            Map<String, Object> v2Doc = admin.getLesson("les-5").publishedDocument();
            ObjectNode approved = approvedDocument(mapper, v2Doc, release);
            Map<String, Object> approvedMap = asMap(mapper, approved);
            String liveV2 = les5Live(sql);
            Map<String, String> snapV2 = protectedSnapshot(sql);
            assertConflict(() -> admin.publishContentRelease("les-5", 1, v1Doc, approvedMap, "stale version"),
                    "");
            assertConflict(() -> admin.publishContentRelease("les-5", 2, v1Doc, approvedMap, "stale document"),
                    "");
            ObjectNode foreignPage = approved.deepCopy();
            ((ObjectNode) foreignPage.path("pages").get(0)).put("pageId", 999999L);
            assertThatThrownBy(() -> admin.publishContentRelease("les-5", 2, v2Doc, asMap(mapper, foreignPage), "foreign page"))
                    .isInstanceOf(RuntimeException.class);
            ObjectNode fewerPages = approved.deepCopy();
            ((ArrayNode) fewerPages.path("pages")).remove(3);
            assertThatThrownBy(() -> admin.publishContentRelease("les-5", 2, v2Doc, asMap(mapper, fewerPages), "page count"))
                    .isInstanceOf(RuntimeException.class);
            ObjectNode otherImage = approved.deepCopy();
            ((ObjectNode) otherImage.path("pages").get(0)).put("imageAssetId", 34L);
            assertThatThrownBy(() -> admin.publishContentRelease("les-5", 2, v2Doc, asMap(mapper, otherImage), "image change"))
                    .isInstanceOf(RuntimeException.class);
            ObjectNode emptyTitle = approved.deepCopy();
            ((ObjectNode) emptyTitle.path("lesson").path("title")).put("nl", "");
            assertThatThrownBy(() -> admin.publishContentRelease("les-5", 2, v2Doc, asMap(mapper, emptyTitle), "empty title"))
                    .isInstanceOf(RuntimeException.class);
            assertThatThrownBy(() -> admin.publishContentRelease("les-5", 2, v2Doc, v2Doc, "no changes"))
                    .isInstanceOf(RuntimeException.class);
            // simulated database failure while appending the version: the live row update must roll back too
            sql.execute("CREATE FUNCTION les5_reject_version() RETURNS trigger AS $$ BEGIN "
                    + "RAISE EXCEPTION 'simulated version failure'; END; $$ LANGUAGE plpgsql");
            sql.execute("CREATE TRIGGER les5_reject_version BEFORE INSERT ON lesson_versions "
                    + "FOR EACH ROW EXECUTE FUNCTION les5_reject_version()");
            assertThatThrownBy(() -> admin.publishContentRelease("les-5", 2, v2Doc, approvedMap, "failure injection"))
                    .isInstanceOf(RuntimeException.class);
            sql.execute("DROP TRIGGER les5_reject_version ON lesson_versions");
            sql.execute("DROP FUNCTION les5_reject_version()");
            assertThat(les5Live(sql)).isEqualTo(liveV2);
            assertThat(protectedSnapshot(sql)).isEqualTo(snapV2);
            assertThat(count(sql, "SELECT count(*) FROM lesson_versions WHERE lesson_id=?", LESSON_ID)).isEqualTo(2);
            ev("scenario invalid/stale: stale version, stale document, foreign pageId, page count, image change, empty title, no-change and injected DB failure all rejected; live rows and versions unchanged (rollback verified)");

            // ---- Existing draft blocks release per the service contract
            long actor = sql.queryForObject("INSERT INTO users (username,email,full_name,password_hash) "
                    + "VALUES ('les5-rehearsal-editor','les5-rehearsal@test.invalid','Rehearsal editor','test-only') RETURNING id", Long.class);
            admin.getOrCreateDraft("les-5", actor);
            assertConflict(() -> admin.publishContentRelease("les-5", 2, v2Doc, approvedMap, "blocked by draft"),
                    "draft must be resolved");
            assertThat(count(sql, "SELECT count(*) FROM lesson_versions WHERE lesson_id=?", LESSON_ID)).isEqualTo(2);
            sql.update("DELETE FROM lesson_drafts WHERE lesson_id=?", LESSON_ID);
            sql.update("DELETE FROM users WHERE id=?", actor);
            ev("scenario draft: an editable draft blocks the release with 409; draft removed from the disposable copy only");

            // ---- Scenario 4: publish the reviewed content (v3)
            var released = admin.publishContentRelease("les-5", 2, v2Doc, approvedMap, "LES-5 reviewed educational content release");
            assertThat(released.versionNumber()).isEqualTo(3);
            assertThat(released.source()).isEqualTo("CONTENT_RELEASE");
            assertThat(versionRows(sql, "AND version_number=1")).isEqualTo(v1Before);
            assertThat(count(sql, "SELECT count(*) FROM lesson_versions WHERE lesson_id=?", LESSON_ID)).isEqualTo(3);
            // exact UTF-8 text in the public rows, all four languages
            for (String language : LANGS) {
                assertThat(text(sql, "SELECT title_" + language + " FROM lessons WHERE id=?", LESSON_ID))
                        .isEqualTo(release.path("lesson").path("title_" + language).textValue());
                assertThat(text(sql, "SELECT description_" + language + " FROM lessons WHERE id=?", LESSON_ID))
                        .isEqualTo(release.path("lesson").path("description_" + language).textValue());
                for (JsonNode page : release.path("pages")) {
                    assertThat(text(sql, "SELECT title_" + language + " FROM lesson_pages WHERE id=?", page.path("id").asLong()))
                            .isEqualTo(page.path("title_" + language).textValue());
                    String content = text(sql, "SELECT content_" + language + " FROM lesson_pages WHERE id=?", page.path("id").asLong());
                    assertThat(content).isEqualTo(page.path("content_" + language).textValue());
                    assertThat(content).doesNotContain("�");
                }
            }
            assertThat(text(sql, "SELECT content_ar FROM lesson_pages WHERE id=8690")).contains("المنطقة السكنية");
            // identities and everything else unchanged
            Map<String, String> after = protectedSnapshot(sql);
            assertThat(after).isEqualTo(before);
            // v3 document equals current public content
            JsonNode v3 = mapper.readTree(text(sql, "SELECT document::text FROM lesson_versions WHERE lesson_id=? AND version_number=3", LESSON_ID));
            ObjectNode liveAfter = liveProjection(sql, mapper);
            assertThat(v3.path("lesson").path("title")).isEqualTo(liveAfter.path("lesson").path("title"));
            assertThat(v3.path("lesson").path("description")).isEqualTo(liveAfter.path("lesson").path("description"));
            for (int i = 0; i < 4; i++) {
                for (String field : List.of("pageId", "pageNumber", "imageAssetId", "title", "content")) {
                    JsonNode actualField = v3.path("pages").get(i).path(field);
                    JsonNode liveField = liveAfter.path("pages").get(i).path(field);
                    if (actualField.isValueNode()) {
                        assertThat(actualField.asText()).as("v3 page %s %s", i, field).isEqualTo(liveField.asText());
                    } else {
                        assertThat(actualField).as("v3 page %s %s", i, field).isEqualTo(liveField);
                    }
                }
            }
            assertThat(v3.path("seo")).isEqualTo(v2.path("seo"));
            assertThat(v3.path("categoryLinks")).isEqualTo(v2.path("categoryLinks"));
            // public API view
            long logsAfterV3 = lessonLogs.list.size();
            var publicLesson = lessons.getLessonByIdOrCode("les-5");
            assertThat(lessonLogs.list.subList((int) logsAfterV3, lessonLogs.list.size()))
                    .noneMatch(e -> e.getFormattedMessage().contains("differs from published version"));
            assertThat(publicLesson.pages()).hasSize(4);
            for (int i = 0; i < 4; i++) {
                JsonNode page = release.path("pages").get(i);
                var served = publicLesson.pages().get(i);
                assertThat(served.id()).isEqualTo(PAGE_IDS.get(i));
                assertThat(served.contentNl()).isEqualTo(page.path("content_nl").textValue());
                assertThat(served.contentFr()).isEqualTo(page.path("content_fr").textValue());
                assertThat(served.contentEn()).isEqualTo(page.path("content_en").textValue());
                assertThat(served.contentAr()).isEqualTo(page.path("content_ar").textValue());
                assertThat(served.imageUrl()).isNotBlank();
            }
            assertThat(publicLesson.publishedSeo() == null || publicLesson.publishedSeo().values().stream()
                    .allMatch(Map::isEmpty)).isTrue();
            ev("scenario release: v3 CONTENT_RELEASE id=" + released.id() + "; four-language text exact (UTF-8); lesson 6, pages 8690-8693, images 33-36, order, progress, categories, media, other 31 lessons unchanged; v1 byte-identical; published SEO stays the empty reviewed CMS SEO (frontend reviewed metadata applies)");
            ev("after release: v3 document md5=" + text(sql, "SELECT md5(document::text) FROM lesson_versions WHERE lesson_id=? AND version_number=3", LESSON_ID)
                    + " public lesson row md5=" + text(sql, "SELECT md5(?)", les5Live(sql)));

            // ---- Scenario 5: idempotent repeat
            assertThat(admin.publishContentRelease("les-5", 2, v2Doc, approvedMap, "LES-5 reviewed educational content release").id())
                    .isEqualTo(released.id());
            assertThat(count(sql, "SELECT count(*) FROM lesson_versions WHERE lesson_id=?", LESSON_ID)).isEqualTo(3);
            ObjectNode differentRetry = approved.deepCopy();
            ((ObjectNode) differentRetry.path("lesson").path("title")).put("nl", "Another title");
            assertConflict(() -> admin.publishContentRelease("les-5", 2, v2Doc, asMap(mapper, differentRetry), "different retry"), "");
            Map<String, Object> v3Doc = admin.getLesson("les-5").publishedDocument();
            assertThatThrownBy(() -> admin.publishContentRelease("les-5", 3, v3Doc, v3Doc, "no changes"))
                    .isInstanceOf(RuntimeException.class);
            assertThat(count(sql, "SELECT count(*) FROM lesson_versions WHERE lesson_id=?", LESSON_ID)).isEqualTo(3);
            assertThat(count(sql, "SELECT count(*) FROM lesson_versions WHERE lesson_id=? AND source='CONTENT_RELEASE'", LESSON_ID)).isEqualTo(2);
            ev("scenario idempotency: identical retry returned the same version id; different retry and no-change request rejected; versions still 3 (BASELINE, CONTENT_RELEASE, CONTENT_RELEASE)");

            // ---- Scenario 6: restart does not overwrite released content (current repo seed still old text)
            String liveReleased = les5Live(sql);
            Map<String, String> snapReleased = protectedSnapshot(sql);
            String versionsReleased = text(sql, "SELECT jsonb_agg(to_jsonb(v) ORDER BY id)::text FROM lesson_versions v WHERE lesson_id=6");
            ctx.close();
            try (ConfigurableApplicationContext restarted = startContext(databaseName, true)) {
                JdbcTemplate sql2 = restarted.getBean(JdbcTemplate.class);
                assertThat(les5Live(sql2)).isEqualTo(liveReleased);
                assertThat(protectedSnapshot(sql2)).isEqualTo(snapReleased);
                assertThat(text(sql2, "SELECT jsonb_agg(to_jsonb(v) ORDER BY id)::text FROM lesson_versions v WHERE lesson_id=6"))
                        .isEqualTo(versionsReleased);
                assertThat(count(sql2, "SELECT count(*) FROM lessons")).isEqualTo(32);
                LessonImportResult unsynced = restarted.getBean(LessonImportService.class).bootstrapFromClasspath();
                ev("restart (repo seed NOT yet synchronised): released content, versions and 31 other lessons unchanged; les-5 = " + les5Item(unsynced));
                assertThat(les5Item(unsynced)).startsWith("CONFLICT").contains("bootstrap JSON differs from published CMS version 3")
                        .doesNotContain("public content differs");
                if (seedEnv != null && !seedEnv.isBlank()) {
                    Path seed = Path.of(seedEnv);
                    ev("seed preview sha256=" + sha256(seed));
                    LessonImportResult synced = bootstrapWithSeed(restarted, seed);
                    assertThat(les5Item(synced)).startsWith("SKIPPED");
                    assertThat(synced.created()).isZero();
                    assertThat(les5Live(sql2)).isEqualTo(liveReleased);
                    assertThat(protectedSnapshot(sql2)).isEqualTo(snapReleased);
                    assertThat(text(sql2, "SELECT jsonb_agg(to_jsonb(v) ORDER BY id)::text FROM lesson_versions v WHERE lesson_id=6"))
                            .isEqualTo(versionsReleased);
                    List<String> others = driftScan.items().stream().filter(i -> "CONFLICT".equals(i.action()))
                            .map(i -> i.lessonCode()).filter(code -> !"les-5".equals(code)).toList();
                    List<String> nowConflicting = synced.items().stream().filter(i -> "CONFLICT".equals(i.action()))
                            .map(i -> i.lessonCode()).toList();
                    assertThat(nowConflicting).doesNotContain("les-5").containsExactlyInAnyOrderElementsOf(others);
                    ev("canonical sync (LES-5-only preview seed, REVIEWED_EXACT): les-5 = " + les5Item(synced)
                            + "; conflicts left (not LES-5, out of scope) = " + nowConflicting);
                }
            }

            // ---- Fresh install with the preview seed (new empty database)
            if (seedEnv != null && !seedEnv.isBlank()) {
                String freshName = "les5_fresh";
                admin0.execute("CREATE DATABASE " + freshName);
                try (ConfigurableApplicationContext fresh = startContext(freshName, false)) {
                    LessonImportResult created = bootstrapWithSeed(fresh, Path.of(seedEnv));
                    JdbcTemplate freshSql = fresh.getBean(JdbcTemplate.class);
                    assertThat(created.errors()).isEmpty();
                    assertThat(count(freshSql, "SELECT count(*) FROM lessons")).isEqualTo(32);
                    for (String language : LANGS) {
                        assertThat(text(freshSql, "SELECT title_" + language + " FROM lessons WHERE lesson_code='les-5'"))
                                .isEqualTo(release.path("lesson").path("title_" + language).textValue());
                        for (JsonNode page : release.path("pages")) {
                            assertThat(text(freshSql, "SELECT content_" + language + " FROM lesson_pages p JOIN lessons l ON l.id=p.lesson_id "
                                    + "WHERE l.lesson_code='les-5' AND p.page_number=?", page.path("page_number").asInt()))
                                    .isEqualTo(page.path("content_" + language).textValue());
                        }
                    }
                    assertThat(count(freshSql, "SELECT count(*) FROM lesson_versions v JOIN lessons l ON l.id=v.lesson_id "
                            + "WHERE l.lesson_code='les-5' AND v.source='BASELINE'")).isEqualTo(1);
                    ev("fresh install with preview seed: 32 lessons created, les-5 text equals the reviewed release in all four languages, one BASELINE version");
                    ev("fresh install limitation: the seed has no bootstrapMedia for les-5, so a fresh database creates les-5 pages without images 33-36");
                }
            }
        } finally {
            lessonLog.detachAppender(lessonLogs);
            String target = System.getenv("RIJVIA_LES5_EVIDENCE");
            Path out = Path.of(target == null || target.isBlank() ? "target/les5-rehearsal-evidence.txt" : target);
            if (out.getParent() != null) {
                Files.createDirectories(out.getParent());
            }
            Files.write(out, evidence, StandardCharsets.UTF_8);
        }
    }
}
