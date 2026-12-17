package com.readyroad.readyroadbackend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.readyroad.readyroadbackend.controller.AdminLessonController;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.DraftResponse;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.LessonDetail;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.ReconcileResult;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.VersionSummary;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.server.ResponseStatusException;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * One generic CMS workflow, proven on two different lessons (les-5 and les-12) in a
 * disposable PostgreSQL: detect drift, adopt the public content as the next version,
 * edit and publish through the draft path, restore an earlier version, and leave every
 * other lesson and every historical version untouched. No lesson-specific code is used.
 */
@Testcontainers
class UnifiedLessonCmsWorkflowPostgreSqlIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6-alpine");

    private static final List<String> DRIFTED = List.of("les-5", "les-12");
    private static final String FAILING = "les-20";

    private static String jdbcUrl(String databaseName) {
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName() + "?", "/" + databaseName + "?");
        return url + (url.contains("?") ? "&" : "?") + "currentSchema=readyroad";
    }

    /** Every test gets its own database inside the shared disposable container. */
    private static ConfigurableApplicationContext startContext(String databaseName) throws Exception {
        try (var connection = POSTGRES.createConnection(""); var statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + databaseName);
        }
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
                        "app.lessons.sync-on-startup=false").applyTo(context.getEnvironment()))
                .run();
    }

    private static long id(JdbcTemplate sql, String code) {
        return sql.queryForObject("SELECT id FROM lessons WHERE lesson_code=?", Long.class, code);
    }

    private static String versionsOf(JdbcTemplate sql, String code) {
        return sql.queryForObject("""
                SELECT coalesce(jsonb_agg(to_jsonb(v) ORDER BY v.version_number),'[]'::jsonb)::text
                FROM lesson_versions v WHERE v.lesson_id=?""", String.class, id(sql, code));
    }

    private static String liveOf(JdbcTemplate sql, String code) {
        return sql.queryForObject("""
                SELECT jsonb_build_object('lesson',to_jsonb(l),'pages',
                  (SELECT jsonb_agg(to_jsonb(p) ORDER BY p.page_number) FROM lesson_pages p WHERE p.lesson_id=l.id))::text
                FROM lessons l WHERE l.lesson_code=?""", String.class, code);
    }

    private static String othersSnapshot(JdbcTemplate sql, List<String> excluded) {
        String list = excluded.stream().map(code -> "'" + code + "'").collect(Collectors.joining(","));
        return sql.queryForObject("""
                SELECT jsonb_build_object(
                  'lessons',(SELECT jsonb_agg(to_jsonb(t) ORDER BY id) FROM lessons t WHERE lesson_code NOT IN (%1$s)),
                  'pages',(SELECT jsonb_agg(to_jsonb(t) ORDER BY id) FROM lesson_pages t
                           WHERE lesson_id NOT IN (SELECT id FROM lessons WHERE lesson_code IN (%1$s))),
                  'versions',(SELECT jsonb_agg(to_jsonb(t) ORDER BY id) FROM lesson_versions t
                           WHERE lesson_id NOT IN (SELECT id FROM lessons WHERE lesson_code IN (%1$s))),
                  'media',(SELECT jsonb_agg(to_jsonb(t) ORDER BY id) FROM lesson_media_assets t))::text
                """.formatted(list), String.class);
    }

    @SuppressWarnings("unchecked")
    private static String firstPageNl(Map<String, Object> document) {
        var pages = (List<Map<String, Object>>) document.get("pages");
        return (String) ((Map<String, Object>) pages.get(0).get("content")).get("nl");
    }

    @SuppressWarnings("unchecked")
    private static void setFirstPageNl(Map<String, Object> document, String text) {
        var pages = (List<Map<String, Object>>) document.get("pages");
        ((Map<String, Object>) pages.get(0).get("content")).put("nl", text);
    }

    @Test
    void anUntouchedDraftDoesNotBlockTheRepairButAnEditedOneIsKept() throws Exception {
        try (ConfigurableApplicationContext context = startContext("cms_draft_repair")) {
            JdbcTemplate sql = context.getBean(JdbcTemplate.class);
            AdminLessonService service = context.getBean(AdminLessonService.class);
            assertThat(context.getBean(LessonImportService.class).bootstrapFromClasspath().errors()).isEmpty();
            sql.update("""
                    INSERT INTO users (username,email,full_name,password_hash)
                    VALUES ('cms-editor','cms-editor@test.invalid','CMS editor','test-only')""");
            long editor = sql.queryForObject("SELECT id FROM users WHERE username='cms-editor'", Long.class);

            // les-1: opened in the editor and left alone. les-2: really edited.
            service.getOrCreateDraft("les-1", editor);
            DraftResponse opened = service.getOrCreateDraft("les-2", editor);
            Map<String, Object> edited = opened.document();
            setFirstPageNl(edited, "Unpublished editor work.");
            service.saveDraft("les-2", opened.revision(), edited, editor);
            for (String code : List.of("les-1", "les-2")) {
                sql.update("UPDATE lesson_pages SET content_nl = content_nl || ' [reviewed]' WHERE lesson_id=?",
                        id(sql, code));
            }

            assertThat(service.reconcileCurrentContent("les-1", "adopt").versionNumber()).isEqualTo(2);
            assertThat(service.getLesson("les-1").versionConsistent()).isTrue();

            assertThatThrownBy(() -> service.reconcileCurrentContent("les-2", "adopt"))
                    .isInstanceOf(ResponseStatusException.class)
                    .hasMessageContaining("draft must be resolved");
            assertThat(sql.queryForList(
                    "SELECT document->'pages'->0->'content'->>'nl' FROM lesson_drafts ORDER BY lesson_id",
                    String.class)).containsExactly("Unpublished editor work.");
        }
    }

    @Test
    void oneWorkflowAdoptsEditsPublishesAndRestoresAnyLesson() throws Exception {
        try (ConfigurableApplicationContext context = startContext("cms_workflow")) {
            JdbcTemplate sql = context.getBean(JdbcTemplate.class);
            AdminLessonService service = context.getBean(AdminLessonService.class);
            ObjectMapper mapper = context.getBean(ObjectMapper.class);
            assertThat(context.getBean(LessonImportService.class).bootstrapFromClasspath().errors()).isEmpty();
            sql.update("""
                    INSERT INTO users (username,email,full_name,password_hash)
                    VALUES ('cms-editor','cms-editor@test.invalid','CMS editor','test-only')""");
            long editor = sql.queryForObject("SELECT id FROM users WHERE username='cms-editor'", Long.class);

            // Reproduce the legacy drift: public text newer than the only BASELINE version.
            List<String> drifted = new ArrayList<>(DRIFTED);
            drifted.add(FAILING);
            for (String code : drifted) {
                sql.update("UPDATE lesson_pages SET content_nl = content_nl || ' [reviewed]' WHERE lesson_id=?",
                        id(sql, code));
            }
            String othersBefore = othersSnapshot(sql, drifted);

            // Gherkin: detect drift. Exactly the three drifted lessons report it.
            for (String code : drifted) {
                LessonDetail detail = service.getLesson(code);
                assertThat(detail.versionConsistent()).as(code).isFalse();
                assertThat(detail.currentVersion()).isEqualTo(1);
                // The normal editing path refuses to start on inconsistent history.
                assertThatThrownBy(() -> service.getOrCreateDraft(code, editor))
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("differs from current public content");
            }
            assertThat(service.getLesson("les-1").versionConsistent()).isTrue();

            // Gherkin: atomic. A failure while building the version leaves nothing behind.
            String failingVersions = versionsOf(sql, FAILING);
            String failingLive = liveOf(sql, FAILING);
            ((LessonBootstrapPostgreSqlIntegrationTest.FailureInjectingObjectMapper) mapper).failOnNextObjectNode();
            assertThatThrownBy(() -> service.reconcileCurrentContent(FAILING, "must roll back"))
                    .isInstanceOf(RuntimeException.class);
            assertThat(versionsOf(sql, FAILING)).isEqualTo(failingVersions);
            assertThat(liveOf(sql, FAILING)).isEqualTo(failingLive);

            // Gherkin: reconcile on two different lessons with the same code path.
            for (String code : DRIFTED) {
                String liveBefore = liveOf(sql, code);
                String v1Before = sql.queryForObject(
                        "SELECT to_jsonb(v)::text FROM lesson_versions v WHERE lesson_id=? AND version_number=1",
                        String.class, id(sql, code));
                VersionSummary adopted = service.reconcileCurrentContent(code, "adopt public text");
                assertThat(adopted.versionNumber()).isEqualTo(2);
                assertThat(liveOf(sql, code)).as("public rows untouched").isEqualTo(liveBefore);
                assertThat(sql.queryForObject(
                        "SELECT to_jsonb(v)::text FROM lesson_versions v WHERE lesson_id=? AND version_number=1",
                        String.class, id(sql, code))).as("history immutable").isEqualTo(v1Before);
                assertThat(service.getLesson(code).versionConsistent()).isTrue();
                // No new version when nothing changed.
                assertThat(service.reconcileCurrentContent(code, "again").versionNumber()).isEqualTo(2);
                assertThat(sql.queryForObject("SELECT count(*) FROM lesson_versions WHERE lesson_id=?",
                        Long.class, id(sql, code))).isEqualTo(2);
            }

            // Gherkin: edit any lesson and publish, then restore, preserving all history.
            for (String code : DRIFTED) {
                String publicBefore = firstPageNl(service.getLesson(code).publishedDocument());
                DraftResponse draft = service.getOrCreateDraft(code, editor);
                Map<String, Object> edited = draft.document();
                setFirstPageNl(edited, publicBefore + " Edited by the unified workflow.");
                DraftResponse saved = service.saveDraft(code, draft.revision(), edited, editor);
                VersionSummary published = service.publishDraft(code, saved.revision(), "unified edit", editor);
                assertThat(published.versionNumber()).isEqualTo(3);
                assertThat(sql.queryForObject(
                        "SELECT content_nl FROM lesson_pages WHERE lesson_id=? AND page_number=1",
                        String.class, id(sql, code))).endsWith("Edited by the unified workflow.");

                String history = versionsOf(sql, code);
                DraftResponse restored = service.restoreVersionAsDraft(code, 1, editor);
                assertThat(restored.baseVersionNumber()).isEqualTo(3);
                assertThatThrownBy(() -> service.restoreVersionAsDraft(code, 1, editor))
                        .isInstanceOf(ResponseStatusException.class);
                // Nothing public changed by restoring into a draft.
                assertThat(sql.queryForObject(
                        "SELECT content_nl FROM lesson_pages WHERE lesson_id=? AND page_number=1",
                        String.class, id(sql, code))).endsWith("Edited by the unified workflow.");
                VersionSummary back = service.publishDraft(code, restored.revision(), "restore v1", editor);
                assertThat(back.versionNumber()).isEqualTo(4);
                String seedText = sql.queryForObject("""
                        SELECT document->'pages'->0->'content'->>'nl' FROM lesson_versions
                        WHERE lesson_id=? AND version_number=1""", String.class, id(sql, code));
                assertThat(sql.queryForObject(
                        "SELECT content_nl FROM lesson_pages WHERE lesson_id=? AND page_number=1",
                        String.class, id(sql, code))).isEqualTo(seedText);
                // Versions 1..3 are byte-identical; a fourth one was appended.
                assertThat(versionsOf(sql, code)).startsWith(history.substring(0, history.length() - 1));
                assertThat(service.getLesson(code).versionConsistent()).isTrue();
                assertThatThrownBy(() -> service.restoreVersionAsDraft(code, 99, editor))
                        .isInstanceOf(ResponseStatusException.class)
                        .hasMessageContaining("not found");
            }

            // Gherkin: bulk repair touches only drifted lessons, once.
            AdminLessonController controller = new AdminLessonController(service, null);
            List<ReconcileResult> results = controller.reconcileAll(null).getBody();
            assertThat(results).hasSize(32);
            assertThat(results.stream().filter(r -> r.outcome().equals("RECONCILED")).map(ReconcileResult::lessonCode))
                    .containsExactly(FAILING);
            assertThat(results.stream().filter(r -> r.outcome().equals("SKIPPED"))).isEmpty();
            assertThat(controller.reconcileAll(null).getBody())
                    .allMatch(r -> r.outcome().equals("CONSISTENT"));
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_versions WHERE lesson_id=?",
                    Long.class, id(sql, FAILING))).isEqualTo(2);

            // Gherkin: protect other lessons, ids and relationships.
            assertThat(othersSnapshot(sql, drifted)).isEqualTo(othersBefore);
            for (String code : drifted) {
                assertThat(service.getLesson(code).id()).isEqualTo(id(sql, code));
            }
        }
    }

    @Test
    void addedImagesPublishAndShowOnThePublicLessonAndStaleDraftsCanBeDiscarded() throws Exception {
        try (ConfigurableApplicationContext context = startContext("cms_images")) {
            JdbcTemplate sql = context.getBean(JdbcTemplate.class);
            AdminLessonService service = context.getBean(AdminLessonService.class);
            com.readyroad.readyroadbackend.service.FileUploadService storage =
                    context.getBean(com.readyroad.readyroadbackend.service.FileUploadService.class);
            assertThat(context.getBean(LessonImportService.class).bootstrapFromClasspath().errors()).isEmpty();
            sql.update("""
                    INSERT INTO users (username,email,full_name,password_hash)
                    VALUES ('image-editor','image-editor@test.invalid','Image editor','test-only')""");
            long editor = sql.queryForObject("SELECT id FROM users WHERE username='image-editor'", Long.class);
            String code = "les-12"; // no seeded images: a lesson that gets its first image
            long lessonId = id(sql, code);
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_pages WHERE lesson_id=? AND image_asset_id IS NOT NULL",
                    Long.class, lessonId)).isZero();

            org.mockito.Mockito.when(storage.uploadLessonImage(org.mockito.ArgumentMatchers.any(),
                    org.mockito.ArgumentMatchers.eq(code), org.mockito.ArgumentMatchers.any()))
                    .thenReturn("/images/lessons/les-12/les-12-page-1-new.png");
            long assetId = service.uploadMedia(code,
                    new org.springframework.mock.web.MockMultipartFile("file", "page-1.png", "image/png",
                            new byte[] {1, 2, 3}), "page-1", editor).id();

            // A draft that is never published can be thrown away; a stale revision cannot.
            DraftResponse first = service.getOrCreateDraft(code, editor);
            assertThatThrownBy(() -> service.discardDraft(code, first.revision() + 1))
                    .isInstanceOf(org.springframework.orm.ObjectOptimisticLockingFailureException.class);
            service.discardDraft(code, first.revision());
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_drafts WHERE lesson_id=?", Long.class, lessonId))
                    .isZero();
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_versions WHERE lesson_id=?", Long.class, lessonId))
                    .isEqualTo(1);
            assertThatThrownBy(() -> service.discardDraft(code, 0)).isInstanceOf(ResponseStatusException.class);

            // Attach the new image to page 1, publish, and read the public lesson.
            DraftResponse draft = service.getOrCreateDraft(code, editor);
            Map<String, Object> document = draft.document();
            @SuppressWarnings("unchecked")
            var pages = (List<Map<String, Object>>) document.get("pages");
            // JSON over HTTP carries small ids as Integer; the editor never sends a Long.
            pages.get(0).put("imageAssetId", Math.toIntExact(assetId));
            DraftResponse saved = service.saveDraft(code, draft.revision(), document, editor);
            service.publishDraft(code, saved.revision(), "add first image", editor);

            assertThat(sql.queryForObject(
                    "SELECT image_asset_id FROM lesson_pages WHERE lesson_id=? AND page_number=1", Long.class, lessonId))
                    .isEqualTo(assetId);
            var publicLesson = context.getBean(LessonService.class).getLessonByIdOrCode(code);
            assertThat(publicLesson.pages().get(0).imageUrl()).isEqualTo("/images/lessons/les-12/les-12-page-1-new.png");
            assertThat(publicLesson.pages().get(1).imageUrl()).isNull();
            // The next editing session still carries the image, so it cannot silently disappear.
            DraftResponse next = service.getOrCreateDraft(code, editor);
            @SuppressWarnings("unchecked")
            var nextPages = (List<Map<String, Object>>) next.document().get("pages");
            assertThat(((Number) nextPages.get(0).get("imageAssetId")).longValue()).isEqualTo(assetId);
            assertThat(service.getLesson(code).versionConsistent()).isTrue();
        }
    }

    @Test
    void adminEndpointsAreRestrictedToAdministrators() throws Exception {
        assertThat(AdminLessonController.class.getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasRole('ADMIN')");
        // The class-level rule covers every new endpoint: none overrides it with a weaker one.
        for (String method : List.of("reconcile", "reconcileAll", "restoreVersion")) {
            var declared = java.util.Arrays.stream(AdminLessonController.class.getDeclaredMethods())
                    .filter(m -> m.getName().equals(method)).toList();
            assertThat(declared).as(method).isNotEmpty();
            assertThat(declared).allMatch(m -> m.getAnnotation(PreAuthorize.class) == null);
        }
    }
}
