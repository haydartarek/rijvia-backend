package com.readyroad.readyroadbackend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.readyroad.readyroadbackend.domain.entity.Lesson;
import com.readyroad.readyroadbackend.domain.entity.LessonCategory;
import com.readyroad.readyroadbackend.domain.entity.LessonDraft;
import com.readyroad.readyroadbackend.domain.entity.LessonMediaAsset;
import com.readyroad.readyroadbackend.domain.entity.LessonPage;
import com.readyroad.readyroadbackend.domain.entity.LessonVersion;
import com.readyroad.readyroadbackend.domain.entity.Category;
import com.readyroad.readyroadbackend.domain.repository.CategoryRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonCategoryRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonDraftRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonMediaAssetRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonRepository;
import com.readyroad.readyroadbackend.domain.repository.LessonVersionRepository;
import com.readyroad.readyroadbackend.mapper.LessonMapper;
import com.readyroad.readyroadbackend.dto.response.LessonImportResult;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.CreateLessonPageRequest;
import com.readyroad.readyroadbackend.dto.admin.AdminLessonDtos.CreateLessonRequest;
import com.readyroad.readyroadbackend.storage.MediaStorageProperties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.persistenceunit.PersistenceManagedTypes;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.boot.test.util.TestPropertyValues;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.flywaydb.core.Flyway;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.mockito.Mockito;

@SpringBootTest(classes = LessonBootstrapPostgreSqlIntegrationTest.Config.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("postgresql")
@TestPropertySource(properties = "app.lessons.sync-on-startup=true")
@Testcontainers
class LessonBootstrapPostgreSqlIntegrationTest {

    @Container
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", LessonBootstrapPostgreSqlIntegrationTest::jdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.url", LessonBootstrapPostgreSqlIntegrationTest::jdbcUrl);
        registry.add("spring.flyway.user", POSTGRES::getUsername);
        registry.add("spring.flyway.password", POSTGRES::getPassword);
        registry.add("spring.flyway.default-schema", () -> "readyroad");
        registry.add("spring.flyway.schemas", () -> "readyroad");
        registry.add("spring.jpa.properties.hibernate.default_schema", () -> "readyroad");
    }

    private static String jdbcUrl() {
        return jdbcUrl(POSTGRES.getDatabaseName());
    }

    private static String jdbcUrl(String databaseName) {
        String url = POSTGRES.getJdbcUrl().replace("/" + POSTGRES.getDatabaseName() + "?", "/" + databaseName + "?");
        return url + (url.contains("?") ? "&" : "?") + "currentSchema=readyroad";
    }

    private static ConfigurableApplicationContext startContext(String url, boolean syncOnStartup) {
        return new SpringApplicationBuilder(Config.class)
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

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @EnableJpaRepositories(basePackageClasses = LessonRepository.class,
            includeFilters = @ComponentScan.Filter(type = org.springframework.context.annotation.FilterType.ASSIGNABLE_TYPE,
                    classes = {LessonRepository.class, LessonVersionRepository.class,
                            LessonDraftRepository.class, LessonMediaAssetRepository.class,
                            LessonCategoryRepository.class, CategoryRepository.class}))
    @Import({LessonImportService.class, LessonCanonicalSyncService.class,
            AdminLessonService.class, LessonService.class})
    static class Config {
        @Bean
        static PersistenceManagedTypes lessonManagedTypes() {
            return PersistenceManagedTypes.of(Lesson.class.getName(), LessonPage.class.getName(),
                    LessonVersion.class.getName(), LessonMediaAsset.class.getName(),
                    LessonDraft.class.getName(), LessonCategory.class.getName(), Category.class.getName());
        }

        @Bean
        ObjectMapper objectMapper() {
            return new FailureInjectingObjectMapper();
        }

        @Bean
        LessonMapper lessonMapper() {
            return new LessonMapper();
        }

        @Bean
        FileUploadService fileUploadService() {
            return Mockito.mock(FileUploadService.class);
        }

        @Bean
        MediaStorageProperties mediaStorageProperties() {
            return new MediaStorageProperties();
        }
    }

    static class FailureInjectingObjectMapper extends ObjectMapper {
        private final AtomicBoolean failNextObjectNode = new AtomicBoolean();

        void failOnNextObjectNode() {
            failNextObjectNode.set(true);
        }

        @Override
        public ObjectNode createObjectNode() {
            if (failNextObjectNode.getAndSet(false)) {
                throw new IllegalStateException("simulated BASELINE document failure");
            }
            return super.createObjectNode();
        }
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired LessonImportService importer;


    @Test
    void f53ExternalImportCannotSelectBootstrapMedia() {
        String uploaded = """
                {"lessons":[{"id":"f53-external-media-test","title":"Untrusted upload",
                "bootstrapMedia":[{"pageNumber":1,"storageKey":"lessons/f53-external-media-test/a.png"}]}]}
                """;
        var bytes = uploaded.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var preview = importer.preview(new java.io.ByteArrayInputStream(bytes));
        assertThat(preview.errors()).anyMatch(message -> message.contains("bootstrapMedia is allowed only"));
        var executed = importer.execute(new java.io.ByteArrayInputStream(bytes));
        assertThat(executed.errors()).anyMatch(message -> message.contains("bootstrapMedia is allowed only"));
        assertThat(executed.created()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lessons WHERE lesson_code=?", Long.class,
                "f53-external-media-test")).isZero();
    }

    @Test
    void f5ExternalImportCannotSelectReviewedExactPolicy() {
        String uploaded = """
                {"lessons":[{"id":"f5-external-policy-test",
                "title":"Untrusted upload","textPolicy":"REVIEWED_EXACT"}]}
                """;
        var result = importer.preview(new java.io.ByteArrayInputStream(
                uploaded.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThat(result.errors()).anyMatch(message ->
                message.contains("allowed only for the bundled canonical resource"));
        assertThat(result.created()).isZero();
        assertThat(result.updated()).isZero();
        var executed = importer.execute(new java.io.ByteArrayInputStream(
                uploaded.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertThat(executed.errors()).anyMatch(message ->
                message.contains("allowed only for the bundled canonical resource"));
        assertThat(executed.created()).isZero();
        assertThat(executed.updated()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM lessons WHERE lesson_code=?",
                Long.class, "f5-external-policy-test")).isZero();
    }

    @Test
    void f5ApprovedSeedMatchesFreshPostgreSqlAndRemainsIdempotent() throws Exception {
        String databaseName = "phase_f5_seed";
        jdbc.execute("CREATE DATABASE " + databaseName);
        try (ConfigurableApplicationContext isolated = startContext(jdbcUrl(databaseName), false)) {
            JdbcTemplate sql = isolated.getBean(JdbcTemplate.class);
            LessonImportService isolatedImporter = isolated.getBean(LessonImportService.class);
            ObjectMapper mapper = isolated.getBean(ObjectMapper.class);

            var first = isolatedImporter.bootstrapFromClasspath();
            assertThat(first.errors()).isEmpty();
            assertThat(first.created()).isEqualTo(32);
            assertThat(first.updated()).isZero();

            try (var stream = java.util.Objects.requireNonNull(
                    getClass().getClassLoader().getResourceAsStream("data/lessons_content.json"))) {
                var seed = mapper.readTree(stream);
                var minutes = Map.of("les-1", 15, "les-2", 12, "les-3", 18, "les-4", 14);
                int seen = 0;
                for (var entry : seed.path("lessons")) {
                    String code = entry.path("id").asText();
                    if (!minutes.containsKey(code)) {
                        continue;
                    }
                    seen++;
                    var lesson = sql.queryForMap("SELECT * FROM lessons WHERE lesson_code=?", code);
                    assertThat(((Number) lesson.get("estimated_minutes")).intValue())
                            .isEqualTo(minutes.get(code));
                    assertThat(lesson.get("icon")).isEqualTo(
                            entry.path("icon").isNull() ? null : entry.path("icon").asText());
                    assertThat(lesson.get("is_active")).isEqualTo(true);
                    for (String lang : List.of("nl", "en", "fr", "ar")) {
                        for (String field : List.of("title", "description")) {
                            String key = field + "_" + lang;
                            assertThat(lesson.get(key)).as(code + " " + key)
                                    .isEqualTo(entry.path(key).asText());
                        }
                    }
                    var media = entry.path("bootstrapMedia");
                    assertThat(media.size()).isEqualTo(entry.path("pages").size());
                    for (var image : media) {
                        int pageNumber = image.path("pageNumber").intValue();
                        var asset = sql.queryForMap("""
                                SELECT m.*, p.id AS linked_page_id
                                FROM lesson_pages p JOIN lesson_media_assets m ON m.id=p.image_asset_id
                                WHERE p.lesson_id=? AND p.page_number=? AND m.lesson_id=p.lesson_id
                                """, lesson.get("id"), pageNumber);
                        assertThat(asset.get("storage_key")).isEqualTo(image.path("storageKey").textValue());
                        assertThat(asset.get("original_filename")).isEqualTo(image.path("originalFilename").textValue());
                        assertThat(asset.get("mime_type")).isEqualTo(image.path("mimeType").textValue());
                        assertThat(((Number) asset.get("size_bytes")).longValue()).isEqualTo(image.path("sizeBytes").longValue());
                        assertThat(asset.get("sha256")).isEqualTo(image.path("sha256").textValue());
                        assertThat(asset.get("storage_provider")).isEqualTo("OBJECT_STORAGE");
                        assertThat(asset.get("status")).isEqualTo("ACTIVE");
                        String version = sql.queryForObject("SELECT document::text FROM lesson_versions WHERE lesson_id=? AND version_number=1", String.class, lesson.get("id"));
                        var baselinePage = mapper.readTree(version).path("pages").get(pageNumber-1);
                        assertThat(baselinePage.path("imageAssetId").longValue()).isEqualTo(((Number) asset.get("id")).longValue());
                        assertThat(baselinePage.path("pageId").longValue()).isEqualTo(((Number) asset.get("linked_page_id")).longValue());
                    }
                    var pages = sql.queryForList(
                            "SELECT * FROM lesson_pages WHERE lesson_id=? ORDER BY page_number", lesson.get("id"));
                    assertThat(pages).hasSize(entry.path("pages").size());
                    for (int i = 0; i < pages.size(); i++) {
                        var expected = entry.path("pages").get(i);
                        var actual = pages.get(i);
                        assertThat(actual.get("page_number")).isEqualTo(expected.path("pageNumber").asInt());
                        for (String lang : List.of("nl", "en", "fr", "ar")) {
                            for (String field : List.of("title", "content")) {
                                String key = field + "_" + lang;
                                assertThat(actual.get(key)).as(code + " page " + i + " " + key)
                                        .isEqualTo(expected.path(key).asText());
                            }
                        }
                    }
                }
                assertThat(seen).isEqualTo(4);
            }

            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_media_assets", Long.class)).isEqualTo(17);
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_pages WHERE image_asset_id IS NOT NULL", Long.class)).isEqualTo(17);
            var mediaBefore = sql.queryForList("SELECT to_jsonb(t)::text FROM lesson_media_assets t ORDER BY id", String.class);
            var lessonsBefore = sql.queryForList("SELECT to_jsonb(t)::text FROM lessons t ORDER BY id", String.class);
            var pagesBefore = sql.queryForList("SELECT to_jsonb(t)::text FROM lesson_pages t ORDER BY id", String.class);
            var versionsBefore = sql.queryForList("SELECT to_jsonb(t)::text FROM lesson_versions t ORDER BY id", String.class);
            var retry = isolatedImporter.bootstrapFromClasspath();
            assertThat(retry.errors()).isEmpty();
            assertThat(retry.created()).isZero();
            assertThat(retry.updated()).isZero();
            assertThat(retry.skipped()).isEqualTo(32);
            assertThat(sql.queryForList("SELECT to_jsonb(t)::text FROM lesson_media_assets t ORDER BY id", String.class))
                    .isEqualTo(mediaBefore);
            assertThat(sql.queryForList("SELECT to_jsonb(t)::text FROM lessons t ORDER BY id", String.class))
                    .isEqualTo(lessonsBefore);
            assertThat(sql.queryForList("SELECT to_jsonb(t)::text FROM lesson_pages t ORDER BY id", String.class))
                    .isEqualTo(pagesBefore);
            assertThat(sql.queryForList("SELECT to_jsonb(t)::text FROM lesson_versions t ORDER BY id", String.class))
                    .isEqualTo(versionsBefore);
        }
    }


    @Test
    void baselineFailureRollsBackNewLessonAndPagesWithoutChangingOtherRecords() {
        String databaseName = "phase_a_failure";
        jdbc.execute("CREATE DATABASE " + databaseName);

        try (ConfigurableApplicationContext isolated = startContext(jdbcUrl(databaseName), false)) {
            JdbcTemplate isolatedJdbc = isolated.getBean(JdbcTemplate.class);
            LessonImportService isolatedImporter = isolated.getBean(LessonImportService.class);
            FailureInjectingObjectMapper isolatedMapper =
                    (FailureInjectingObjectMapper) isolated.getBean(ObjectMapper.class);

            assertThat(isolatedJdbc.queryForObject("SELECT count(*) FROM lessons", Long.class)).isZero();
            isolatedJdbc.update("""
                    INSERT INTO users (username,email,full_name,password_hash)
                    VALUES ('bootstrap-witness','bootstrap-witness@test.invalid','Bootstrap witness','test-only')
                    """);
            long witnessId = isolatedJdbc.queryForObject(
                    "SELECT id FROM users WHERE username='bootstrap-witness'", Long.class);

            isolatedMapper.failOnNextObjectNode();
            String report;
            try {
                report = String.join("; ", isolatedImporter.bootstrapFromClasspath().errors());
            } catch (RuntimeException failure) {
                report = failure.getMessage();
            }

            assertThat(report).contains("les-0", "BASELINE");
            assertThat(isolatedJdbc.queryForObject("SELECT count(*) FROM lessons", Long.class)).isZero();
            assertThat(isolatedJdbc.queryForObject("SELECT count(*) FROM lesson_pages", Long.class)).isZero();
            assertThat(isolatedJdbc.queryForObject("SELECT count(*) FROM lesson_versions", Long.class)).isZero();
            assertThat(isolatedJdbc.queryForObject("SELECT id FROM users WHERE username='bootstrap-witness'",
                    Long.class)).isEqualTo(witnessId);
        }
    }

    @Test
    void freshBootstrapThenRestartPreservesPublishedAndConflictingLessons() {
        assertThat(count("SELECT count(*) FROM lessons")).isEqualTo(32);
        assertThat(count("SELECT count(*) FROM lesson_versions")).isEqualTo(32);
        assertThat(count("SELECT count(*) FROM lesson_pages")).isPositive();
        assertThat(count("SELECT count(*) FROM lesson_versions WHERE source='BASELINE' AND version_number=1"))
                .isEqualTo(32);

        long lesson1 = id("les-1");
        long lesson2 = id("les-2");
        long firstPage = jdbc.queryForObject(
                "SELECT id FROM lesson_pages WHERE lesson_id=? AND page_number=1", Long.class, lesson1);
        long unrelatedId = id("les-31");
        long unrelatedPage = jdbc.queryForObject(
                "SELECT id FROM lesson_pages WHERE lesson_id=? AND page_number=1", Long.class, unrelatedId);

        jdbc.update("""
                INSERT INTO users (username,email,full_name,password_hash)
                VALUES ('bootstrap-student','bootstrap@test.invalid','Bootstrap student','test-only')
                """);
        jdbc.update("""
                INSERT INTO user_lesson_progress (user_id,lesson_id,status,pages_read)
                SELECT id, ?, 'IN_PROGRESS', 1 FROM users WHERE username='bootstrap-student'
                """, lesson1);
        long imageId = jdbc.queryForObject("""
                INSERT INTO lesson_media_assets
                    (lesson_id,storage_key,storage_provider,original_filename,mime_type,size_bytes,status)
                VALUES (?, 'lessons/les-1/bootstrap-test.png', 'LOCAL', 'bootstrap-test.png',
                        'image/png', 1, 'ACTIVE') RETURNING id
                """, Long.class, lesson1);
        jdbc.update("UPDATE lesson_pages SET image_asset_id=? WHERE id=?", imageId, firstPage);
        jdbc.update("UPDATE lessons SET title_nl='Approved later title' WHERE id=?", lesson1);
        jdbc.update("""
                INSERT INTO lesson_versions (lesson_id,version_number,document,source,change_note)
                SELECT ?, 2,
                       jsonb_set(jsonb_set(document,'{lesson,title,nl}',
                           to_jsonb('Approved later title'::text)),
                           '{pages,0,imageAssetId}',to_jsonb(?::bigint)),
                       'CMS', 'isolated approved publication'
                FROM lesson_versions WHERE lesson_id=? AND version_number=1
                """, lesson1, imageId, lesson1);
        jdbc.update("UPDATE lessons SET title_nl='Unpublished divergent title' WHERE id=?", lesson2);

        LessonImportResult conflicts = importer.bootstrapFromClasspath();
        assertThat(conflicts.created()).isZero();
        assertThat(conflicts.updated()).isZero();
        assertThat(conflicts.errors()).anySatisfy(error ->
                assertThat(error).contains("les-1", "bootstrap JSON differs"));
        assertThat(conflicts.errors()).noneSatisfy(error ->
                assertThat(error).contains("les-1", "public content differs"));
        assertThat(conflicts.errors()).anySatisfy(error ->
                assertThat(error).contains("les-2", "public content differs"));

        try (ConfigurableApplicationContext restarted = startContext(jdbcUrl(), true)) {
            assertThat(restarted.isActive()).isTrue();
        }

        assertThat(count("SELECT count(*) FROM lessons")).isEqualTo(32);
        assertThat(count("SELECT count(*) FROM lesson_versions")).isEqualTo(33);
        assertThat(count("SELECT count(*) FROM lesson_versions WHERE lesson_id=" + lesson1)).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM lesson_versions WHERE lesson_id=" + lesson2)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM user_lesson_progress WHERE lesson_id=" + lesson1)).isOne();
        assertThat(jdbc.queryForObject("SELECT title_nl FROM lessons WHERE id=?", String.class, lesson1))
                .isEqualTo("Approved later title");
        assertThat(jdbc.queryForObject("SELECT title_nl FROM lessons WHERE id=?", String.class, lesson2))
                .isEqualTo("Unpublished divergent title");
        assertThat(jdbc.queryForObject("SELECT id FROM lesson_pages WHERE lesson_id=? AND page_number=1",
                Long.class, lesson1)).isEqualTo(firstPage);
        assertThat(jdbc.queryForObject("SELECT image_asset_id FROM lesson_pages WHERE id=?",
                Long.class, firstPage)).isEqualTo(imageId);
        assertThat(jdbc.queryForObject("SELECT id FROM lesson_pages WHERE lesson_id=? AND page_number=1",
                Long.class, unrelatedId)).isEqualTo(unrelatedPage);
    }

    @Test
    void cmsPublishingPreservesPageIdentityAndRejectsUnsafeStructures() {
        String databaseName = "phase_b_identity";
        jdbc.execute("CREATE DATABASE " + databaseName);
        try (ConfigurableApplicationContext isolated = startContext(jdbcUrl(databaseName), true)) {
            JdbcTemplate sql = isolated.getBean(JdbcTemplate.class);
            AdminLessonService admin = isolated.getBean(AdminLessonService.class);
            ObjectMapper mapper = isolated.getBean(ObjectMapper.class);
            long actor = sql.queryForObject("""
                    INSERT INTO users (username,email,full_name,password_hash)
                    VALUES ('phase-b-editor','phase-b-editor@test.invalid','Phase B editor','test-only') RETURNING id
                    """, Long.class);
            long lessonId = sql.queryForObject(
                    "SELECT id FROM lessons WHERE lesson_code='les-25'", Long.class);
            List<Long> originalIds = pageIds(sql, lessonId);
            assertThat(originalIds.size()).isGreaterThan(1);
            long firstId = originalIds.get(0);
            sql.update("""
                    INSERT INTO user_lesson_progress (user_id,lesson_id,status,pages_read)
                    VALUES (?, ?, 'IN_PROGRESS', 1)
                    """, actor, lessonId);
            long assetId = sql.queryForObject("""
                    INSERT INTO lesson_media_assets
                        (lesson_id,storage_key,storage_provider,original_filename,mime_type,size_bytes,status)
                    VALUES (?, 'lessons/les-25/phase-b.png', 'LOCAL', 'phase-b.png',
                            'image/png', 1, 'ACTIVE') RETURNING id
                    """, Long.class, lessonId);
            sql.update("UPDATE lesson_pages SET image_asset_id=? WHERE id=?", assetId, firstId);
            sql.update("""
                    INSERT INTO lesson_versions (lesson_id,version_number,document,source,change_note)
                    SELECT ?, 2, jsonb_set(document,'{pages,0,imageAssetId}',to_jsonb(?::bigint)),
                           'CMS', 'isolated image publication'
                    FROM lesson_versions WHERE lesson_id=? AND version_number=1
                    """, lessonId, assetId, lessonId);

            var draft = admin.getOrCreateDraft("les-25", actor);
            ObjectNode edited = (ObjectNode) mapper.valueToTree(draft.document());
            assertThat(edited.at("/pages/0/pageId").asLong()).isEqualTo(firstId);
            ((ObjectNode) edited.at("/pages/0/title")).put("en", "Identity stable title");
            var saved = admin.saveDraft("les-25", draft.revision(), asDocument(mapper, edited), actor);
            var published = admin.publishDraft("les-25", saved.revision(), "content edit", actor);
            assertThat(published.versionNumber()).isEqualTo(3);
            assertThat(pageIds(sql, lessonId)).containsExactlyElementsOf(originalIds);
            assertThat(sql.queryForObject("SELECT image_asset_id FROM lesson_pages WHERE id=?",
                    Long.class, firstId)).isEqualTo(assetId);
            assertThat(sql.queryForObject("SELECT count(*) FROM user_lesson_progress WHERE user_id=? AND lesson_id=?",
                    Long.class, actor, lessonId)).isOne();
            assertThat(sql.queryForObject("SELECT title_en FROM lesson_pages WHERE id=?",
                    String.class, firstId)).isEqualTo("Identity stable title");
            assertThat(sql.queryForObject("SELECT document->'pages'->0->>'pageId' FROM lesson_versions "
                    + "WHERE lesson_id=? AND version_number=3", String.class, lessonId))
                    .isEqualTo(Long.toString(firstId));
            assertThat(sql.queryForObject("SELECT document->'pages'->0->'title'->>'en' FROM lesson_versions "
                    + "WHERE lesson_id=? AND version_number=2", String.class, lessonId))
                    .isNotEqualTo("Identity stable title");

            var nextDraft = admin.getOrCreateDraft("les-25", actor);
            long foreignId = sql.queryForObject("SELECT p.id FROM lesson_pages p JOIN lessons l ON l.id=p.lesson_id "
                    + "WHERE l.lesson_code='les-24' AND p.page_number=1", Long.class);
            ObjectNode foreign = (ObjectNode) mapper.valueToTree(nextDraft.document());
            ((ObjectNode) foreign.at("/pages/0")).put("pageId", foreignId);
            assertThatThrownBy(() -> admin.saveDraft("les-25", nextDraft.revision(),
                    asDocument(mapper, foreign), actor)).isInstanceOf(IllegalArgumentException.class);

            ObjectNode duplicateId = (ObjectNode) mapper.valueToTree(nextDraft.document());
            ((ObjectNode) duplicateId.at("/pages/1")).put("pageId", firstId);
            assertThatThrownBy(() -> admin.saveDraft("les-25", nextDraft.revision(),
                    asDocument(mapper, duplicateId), actor)).isInstanceOf(IllegalArgumentException.class);

            ObjectNode duplicateNumber = (ObjectNode) mapper.valueToTree(nextDraft.document());
            ((ObjectNode) duplicateNumber.at("/pages/1")).put("pageNumber", 1);
            assertThatThrownBy(() -> admin.saveDraft("les-25", nextDraft.revision(),
                    asDocument(mapper, duplicateNumber), actor)).isInstanceOf(IllegalArgumentException.class);

            ObjectNode removed = (ObjectNode) mapper.valueToTree(nextDraft.document());
            ((ArrayNode) removed.path("pages")).remove(0);
            assertThatThrownBy(() -> admin.saveDraft("les-25", nextDraft.revision(),
                    asDocument(mapper, removed), actor)).isInstanceOf(IllegalArgumentException.class);

            ObjectNode reordered = (ObjectNode) mapper.valueToTree(nextDraft.document());
            ArrayNode reorderedPages = (ArrayNode) reordered.path("pages");
            var first = reorderedPages.get(0).deepCopy();
            reorderedPages.set(0, reorderedPages.get(1));
            reorderedPages.set(1, first);
            assertThatThrownBy(() -> admin.saveDraft("les-25", nextDraft.revision(),
                    asDocument(mapper, reordered), actor)).isInstanceOf(IllegalArgumentException.class);

            ObjectNode invalidImage = (ObjectNode) mapper.valueToTree(nextDraft.document());
            ((ObjectNode) invalidImage.at("/pages/0")).put("imageAssetId", Long.MAX_VALUE);
            assertThatThrownBy(() -> admin.saveDraft("les-25", nextDraft.revision(),
                    asDocument(mapper, invalidImage), actor)).isInstanceOf(IllegalArgumentException.class);
            assertThat(pageIds(sql, lessonId)).containsExactlyElementsOf(originalIds);

            ObjectNode appended = (ObjectNode) mapper.valueToTree(nextDraft.document());
            ArrayNode appendPages = (ArrayNode) appended.path("pages");
            ObjectNode newPage = appendPages.addObject();
            newPage.putNull("pageId");
            newPage.put("pageNumber", appendPages.size());
            newPage.putNull("imageAssetId");
            newPage.set("title", appendPages.get(0).path("title").deepCopy());
            newPage.set("content", appendPages.get(0).path("content").deepCopy());
            var savedAppend = admin.saveDraft("les-25", nextDraft.revision(),
                    asDocument(mapper, appended), actor);
            var withNewPage = admin.publishDraft("les-25", savedAppend.revision(), "append page", actor);
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_drafts WHERE lesson_id=?",
                    Long.class, lessonId)).as("draft after publishing appended page").isZero();
            List<Long> withAppendedId = pageIds(sql, lessonId);
            assertThat(withAppendedId.subList(0, originalIds.size())).containsExactlyElementsOf(originalIds);
            assertThat(withAppendedId.get(withAppendedId.size() - 1)).isPositive();
            assertThat(sql.queryForObject("SELECT document->'pages'->?->>'pageId' FROM lesson_versions "
                    + "WHERE lesson_id=? AND version_number=?", String.class,
                    originalIds.size(), lessonId, withNewPage.versionNumber()))
                    .isEqualTo(Long.toString(withAppendedId.get(withAppendedId.size() - 1)));

            sql.update("""
                    INSERT INTO lesson_versions (lesson_id,version_number,document,source,change_note)
                    SELECT ?, ?, jsonb_set(v.document,'{pages}',
                        (SELECT jsonb_agg(p.page - 'pageId' ORDER BY p.ordinality)
                         FROM jsonb_array_elements(v.document->'pages')
                         WITH ORDINALITY AS p(page, ordinality))),
                        'CMS', 'isolated legacy document'
                    FROM lesson_versions v WHERE v.lesson_id=? AND v.version_number=?
                    """, lessonId, withNewPage.versionNumber() + 1,
                    lessonId, withNewPage.versionNumber());
            var legacyDraft = admin.getOrCreateDraft("les-25", actor);
            assertThat(legacyDraft.baseVersionNumber()).isEqualTo(withNewPage.versionNumber() + 1);
            assertThat(sql.queryForObject("SELECT revision FROM lesson_drafts WHERE lesson_id=?",
                    Long.class, lessonId)).as("legacy draft revision after load")
                    .isEqualTo(legacyDraft.revision());
            assertThat(mapper.valueToTree(legacyDraft.document()).at("/pages/0/pageId").asLong())
                    .isEqualTo(firstId);
            assertThat(sql.queryForObject("SELECT document->'pages'->0->>'pageId' FROM lesson_versions "
                    + "WHERE lesson_id=? AND version_number=?", String.class,
                    lessonId, legacyDraft.baseVersionNumber())).isNull();

            long otherLessonId = sql.queryForObject(
                    "SELECT id FROM lessons WHERE lesson_code='les-24'", Long.class);
            assertThat(pageIds(sql, otherLessonId).size()).isGreaterThan(1);
            sql.update("""
                    INSERT INTO lesson_versions (lesson_id,version_number,document,source,change_note)
                    SELECT ?, 2, jsonb_set(jsonb_set(v.document,'{pages}',
                        (SELECT jsonb_agg(p.page - 'pageId' ORDER BY p.ordinality)
                         FROM jsonb_array_elements(v.document->'pages')
                         WITH ORDINALITY AS p(page, ordinality))),
                        '{pages,1,pageNumber}', '1'::jsonb),
                        'CMS', 'isolated ambiguous legacy document'
                    FROM lesson_versions v WHERE v.lesson_id=? AND v.version_number=1
                    """, otherLessonId, otherLessonId);
            assertThatThrownBy(() -> admin.getOrCreateDraft("les-24", actor))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

            var created = admin.createLesson(new CreateLessonRequest(
                    "phase-b-new", "New AR", "New NL", "New FR", "New EN",
                    null, null, null, null, null, 100, 5,
                    new CreateLessonPageRequest("Page AR", "Page NL", "Page FR", "Page EN",
                            "Text AR", "Text NL", "Text FR", "Text EN")), actor);
            assertThat(created.id()).isPositive();
            assertThat(mapper.valueToTree(created.publishedDocument()).at("/pages/0/pageId").asLong())
                    .isPositive();
            assertThat(sql.queryForObject("SELECT revision FROM lesson_drafts WHERE lesson_id=?",
                    Long.class, lessonId)).as("legacy draft revision after new lesson creation")
                    .isEqualTo(legacyDraft.revision());

            ObjectNode failedEdit = (ObjectNode) mapper.valueToTree(legacyDraft.document());
            ((ObjectNode) failedEdit.at("/pages/0/title")).put("en", "Should roll back");
            var savedFailure = admin.saveDraft("les-25", legacyDraft.revision(),
                    asDocument(mapper, failedEdit), actor);
            sql.execute("""
                    CREATE FUNCTION phase_b_reject_version() RETURNS trigger AS $$
                    BEGIN RAISE EXCEPTION 'simulated version write failure'; END;
                    $$ LANGUAGE plpgsql
                    """);
            sql.execute("""
                    CREATE TRIGGER phase_b_reject_version BEFORE INSERT ON lesson_versions
                    FOR EACH ROW EXECUTE FUNCTION phase_b_reject_version()
                    """);
            assertThatThrownBy(() -> admin.publishDraft("les-25", savedFailure.revision(),
                    "must roll back", actor)).isInstanceOf(RuntimeException.class);
            assertThat(sql.queryForObject("SELECT title_en FROM lesson_pages WHERE id=?",
                    String.class, firstId)).isEqualTo("Identity stable title");
            assertThat(pageIds(sql, lessonId)).containsExactlyElementsOf(withAppendedId);
            assertThat(sql.queryForObject("SELECT image_asset_id FROM lesson_pages WHERE id=?",
                    Long.class, firstId)).isEqualTo(assetId);
            assertThat(sql.queryForObject("SELECT count(*) FROM user_lesson_progress WHERE user_id=? AND lesson_id=?",
                    Long.class, actor, lessonId)).isOne();
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_versions WHERE lesson_id=?",
                    Long.class, lessonId)).isEqualTo(legacyDraft.baseVersionNumber());
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_drafts WHERE lesson_id=?",
                    Long.class, lessonId)).isOne();

        }
    }

    @Test
    void contentReleasePreservesIdentityHistoryAndRollsBackFailedPublication() {
        String databaseName = "phase_c_release";
        jdbc.execute("CREATE DATABASE " + databaseName);
        try (ConfigurableApplicationContext isolated = startContext(jdbcUrl(databaseName), true)) {
            JdbcTemplate sql = isolated.getBean(JdbcTemplate.class);
            AdminLessonService admin = isolated.getBean(AdminLessonService.class);
            ObjectMapper mapper = isolated.getBean(ObjectMapper.class);
            long lessonId = sql.queryForObject(
                    "SELECT id FROM lessons WHERE lesson_code='les-25'", Long.class);
            List<Long> originalIds = pageIds(sql, lessonId);
            long firstId = originalIds.get(0);
            long userId = sql.queryForObject("""
                    INSERT INTO users (username,email,full_name,password_hash)
                    VALUES ('release-student','release-student@test.invalid','Student','test-only') RETURNING id
                    """, Long.class);
            sql.update("INSERT INTO user_lesson_progress (user_id,lesson_id,status,pages_read) "
                    + "VALUES (?, ?, 'IN_PROGRESS', 1)", userId, lessonId);
            long assetId = sql.queryForObject("""
                    INSERT INTO lesson_media_assets
                        (lesson_id,storage_key,storage_provider,original_filename,mime_type,size_bytes,status)
                    VALUES (?, 'lessons/les-25/release.png', 'LOCAL', 'release.png',
                            'image/png', 1, 'ACTIVE') RETURNING id
                    """, Long.class, lessonId);
            sql.update("UPDATE lesson_pages SET image_asset_id=? WHERE id=?", assetId, firstId);
            sql.update("""
                    INSERT INTO lesson_versions (lesson_id,version_number,document,source,change_note)
                    SELECT ?, 2, jsonb_set(document,'{pages,0,imageAssetId}',to_jsonb(?::bigint)),
                           'CMS', 'isolated image publication'
                    FROM lesson_versions WHERE lesson_id=? AND version_number=1
                    """, lessonId, assetId, lessonId);

            Map<String, Object> expected = admin.getLesson("les-25").publishedDocument();
            ObjectNode approvedNode = (ObjectNode) mapper.valueToTree(expected);
            ((ObjectNode) approvedNode.at("/pages/0/title")).put("en", "Controlled release title");
            approvedNode.put("releaseMarker", "preserved document data");
            Map<String, Object> approved = asDocument(mapper, approvedNode);
            var released = admin.publishContentRelease("les-25", 2, expected, approved,
                    "approved content release");
            assertThat(released.versionNumber()).isEqualTo(3);
            assertThat(released.source()).isEqualTo("CONTENT_RELEASE");
            assertThat(admin.getVersionHistory("les-25").get(0).source())
                    .isEqualTo("CONTENT_RELEASE");
            assertThat(admin.getLesson("les-25").publishedDocument())
                    .containsEntry("releaseMarker", "preserved document data");
            assertThat(admin.getLesson("les-25").publishedDocument().get("seo"))
                    .isEqualTo(expected.get("seo"));
            assertThat(pageIds(sql, lessonId)).containsExactlyElementsOf(originalIds);
            assertThat(sql.queryForObject("SELECT image_asset_id FROM lesson_pages WHERE id=?",
                    Long.class, firstId)).isEqualTo(assetId);
            assertThat(sql.queryForObject("SELECT count(*) FROM user_lesson_progress "
                    + "WHERE user_id=? AND lesson_id=?", Long.class, userId, lessonId)).isOne();
            assertThat(sql.queryForObject("SELECT title_en FROM lesson_pages WHERE id=?",
                    String.class, firstId)).isEqualTo("Controlled release title");
            assertThat(sql.queryForObject("SELECT document->'pages'->0->'title'->>'en' "
                    + "FROM lesson_versions WHERE lesson_id=? AND version_number=2",
                    String.class, lessonId)).isNotEqualTo("Controlled release title");
            assertThat(admin.publishContentRelease("les-25", 2, expected, approved,
                    "approved content release").id()).isEqualTo(released.id());
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_versions WHERE lesson_id=?",
                    Long.class, lessonId)).isEqualTo(3);

            ObjectNode staleExpected = (ObjectNode) mapper.valueToTree(expected);
            ((ObjectNode) staleExpected.at("/pages/0/title")).put("en", "Wrong expected title");
            assertThatThrownBy(() -> admin.publishContentRelease("les-25", 3,
                    asDocument(mapper, staleExpected), approved, "invalid expected"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
            assertThatThrownBy(() -> admin.publishContentRelease("les-25", 1,
                    expected, approved, "stale release"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);

            Map<String, Object> current = admin.getLesson("les-25").publishedDocument();
            ObjectNode invalidPageId = (ObjectNode) mapper.valueToTree(current);
            ((ObjectNode) invalidPageId.at("/pages/0")).put("pageId", Long.MAX_VALUE);
            assertThatThrownBy(() -> admin.publishContentRelease("les-25", 3,
                    current, asDocument(mapper, invalidPageId), "foreign page"))
                    .isInstanceOf(IllegalArgumentException.class);

            ObjectNode nextNode = (ObjectNode) mapper.valueToTree(current);
            ((ObjectNode) nextNode.at("/pages/0/title")).put("en", "Should roll back");
            Map<String, Object> next = asDocument(mapper, nextNode);
            sql.update("UPDATE lesson_pages SET title_en='Unexpected public edit' WHERE id=?", firstId);
            assertThatThrownBy(() -> admin.publishContentRelease("les-25", 3,
                    current, next, "must reject divergence"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
            sql.update("UPDATE lesson_pages SET title_en='Controlled release title' WHERE id=?", firstId);

            sql.execute("""
                    CREATE FUNCTION phase_c_reject_version() RETURNS trigger AS $$
                    BEGIN RAISE EXCEPTION 'simulated version write failure'; END;
                    $$ LANGUAGE plpgsql
                    """);
            sql.execute("""
                    CREATE TRIGGER phase_c_reject_version BEFORE INSERT ON lesson_versions
                    FOR EACH ROW EXECUTE FUNCTION phase_c_reject_version()
                    """);
            assertThatThrownBy(() -> admin.publishContentRelease("les-25", 3,
                    current, next, "must roll back"))
                    .isInstanceOf(RuntimeException.class);
            assertThat(sql.queryForObject("SELECT title_en FROM lesson_pages WHERE id=?",
                    String.class, firstId)).isEqualTo("Controlled release title");
            assertThat(pageIds(sql, lessonId)).containsExactlyElementsOf(originalIds);
            assertThat(sql.queryForObject("SELECT image_asset_id FROM lesson_pages WHERE id=?",
                    Long.class, firstId)).isEqualTo(assetId);
            assertThat(sql.queryForObject("SELECT count(*) FROM user_lesson_progress "
                    + "WHERE user_id=? AND lesson_id=?", Long.class, userId, lessonId)).isOne();
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_versions WHERE lesson_id=?",
                    Long.class, lessonId)).isEqualTo(3);

            sql.execute("DROP TRIGGER phase_c_reject_version ON lesson_versions");
            var cmsDraft = admin.getOrCreateDraft("les-25", userId);
            assertThat(cmsDraft.baseVersionNumber()).isEqualTo(3);
            assertThat(cmsDraft.document()).containsEntry("releaseMarker", "preserved document data");
            assertThatThrownBy(() -> admin.publishContentRelease("les-25", 3,
                    current, next, "draft conflict"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
            ObjectNode cmsNode = (ObjectNode) mapper.valueToTree(cmsDraft.document());
            ((ObjectNode) cmsNode.at("/pages/0/title")).put("en", "CMS after release");
            var savedCms = admin.saveDraft("les-25", cmsDraft.revision(),
                    asDocument(mapper, cmsNode), userId);
            var cmsVersion = admin.publishDraft("les-25", savedCms.revision(),
                    "CMS after content release", userId);
            assertThat(cmsVersion.versionNumber()).isEqualTo(4);
            assertThat(cmsVersion.source()).isEqualTo("CMS");
            assertThat(pageIds(sql, lessonId)).containsExactlyElementsOf(originalIds);
            assertThat(admin.getLesson("les-25").publishedDocument())
                    .containsEntry("releaseMarker", "preserved document data");
        }
    }

    @Test
    void competingContentReleasesCannotAllocateTheSameVersion() throws Exception {
        String databaseName = "phase_c_concurrent";
        jdbc.execute("CREATE DATABASE " + databaseName);
        try (ConfigurableApplicationContext isolated = startContext(jdbcUrl(databaseName), true)) {
            JdbcTemplate sql = isolated.getBean(JdbcTemplate.class);
            AdminLessonService admin = isolated.getBean(AdminLessonService.class);
            ObjectMapper mapper = isolated.getBean(ObjectMapper.class);
            Map<String, Object> expected = admin.getLesson("les-25").publishedDocument();
            ObjectNode first = (ObjectNode) mapper.valueToTree(expected);
            ObjectNode second = (ObjectNode) mapper.valueToTree(expected);
            ((ObjectNode) first.at("/pages/0/title")).put("en", "Concurrent first");
            ((ObjectNode) second.at("/pages/0/title")).put("en", "Concurrent second");
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService workers = Executors.newFixedThreadPool(2);
            try {
                Future<String> firstResult = workers.submit(() -> concurrentRelease(admin, mapper,
                        expected, first, ready, start));
                Future<String> secondResult = workers.submit(() -> concurrentRelease(admin, mapper,
                        expected, second, ready, start));
                assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
                start.countDown();
                assertThat(List.of(firstResult.get(30, TimeUnit.SECONDS),
                        secondResult.get(30, TimeUnit.SECONDS)))
                        .containsExactlyInAnyOrder("PUBLISHED", "CONFLICT");
                long lessonId = sql.queryForObject("SELECT id FROM lessons WHERE lesson_code='les-25'",
                        Long.class);
                assertThat(sql.queryForObject("SELECT count(*) FROM lesson_versions WHERE lesson_id=?",
                        Long.class, lessonId)).isEqualTo(2);
                assertThat(sql.queryForObject("SELECT source FROM lesson_versions "
                        + "WHERE lesson_id=? AND version_number=2", String.class, lessonId))
                        .isEqualTo("CONTENT_RELEASE");
            } finally {
                workers.shutdownNow();
            }
        }
    }

    @Test
    void v83UpgradesPopulatedV82WithoutChangingHistoricalVersions() {
        String databaseName = "phase_c_upgrade";
        jdbc.execute("CREATE DATABASE " + databaseName);
        String url = jdbcUrl(databaseName);
        Flyway.configure()
                .dataSource(url, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration-postgresql")
                .schemas("readyroad")
                .defaultSchema("readyroad")
                .target("82")
                .load()
                .migrate();
        JdbcTemplate before = new JdbcTemplate(new DriverManagerDataSource(
                url, POSTGRES.getUsername(), POSTGRES.getPassword()));
        long lessonId = before.queryForObject("""
                INSERT INTO lessons (lesson_code,title_ar,title_nl,title_fr,title_en)
                VALUES ('phase-c-upgrade','AR','NL','FR','EN') RETURNING id
                """, Long.class);
        before.update("INSERT INTO lesson_versions (lesson_id,version_number,document,source) "
                + "VALUES (?,1,'{\"snapshot\":\"before\"}'::jsonb,'BASELINE')", lessonId);
        long historicalId = before.queryForObject(
                "SELECT id FROM lesson_versions WHERE lesson_id=?", Long.class, lessonId);

        try (ConfigurableApplicationContext upgraded = startContext(url, false)) {
            JdbcTemplate sql = upgraded.getBean(JdbcTemplate.class);
            // Later migrations are expected on top of 83, so do not pin the latest version here.
            assertThat(sql.queryForObject("SELECT count(*) FROM flyway_schema_history "
                    + "WHERE success=false", Long.class)).isZero();
            assertThat(sql.queryForObject("SELECT count(*) FROM flyway_schema_history "
                    + "WHERE success=true AND version='83'", Long.class)).isEqualTo(1);
            assertThat(sql.queryForObject("SELECT id FROM lesson_versions "
                    + "WHERE lesson_id=? AND version_number=1", Long.class, lessonId))
                    .isEqualTo(historicalId);
            assertThat(sql.queryForObject("SELECT document->>'snapshot' FROM lesson_versions "
                    + "WHERE lesson_id=? AND version_number=1", String.class, lessonId))
                    .isEqualTo("before");
            assertThat(sql.queryForObject("SELECT source FROM lesson_versions "
                    + "WHERE lesson_id=? AND version_number=1", String.class, lessonId))
                    .isEqualTo("BASELINE");
            sql.update("INSERT INTO lesson_versions (lesson_id,version_number,document,source) "
                    + "VALUES (?,2,'{\"snapshot\":\"after\"}'::jsonb,'CONTENT_RELEASE')", lessonId);
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_versions WHERE lesson_id=?",
                    Long.class, lessonId)).isEqualTo(2);
        }
    }

    @Test
    void publishedSeoStaysPrivateUntilPublicationAndFollowsConsistentVersions() {
        String databaseName = "phase_e_seo";
        jdbc.execute("CREATE DATABASE " + databaseName);
        try (ConfigurableApplicationContext isolated = startContext(jdbcUrl(databaseName), true)) {
            JdbcTemplate sql = isolated.getBean(JdbcTemplate.class);
            AdminLessonService admin = isolated.getBean(AdminLessonService.class);
            LessonService publicLessons = isolated.getBean(LessonService.class);
            ObjectMapper mapper = isolated.getBean(ObjectMapper.class);
            long actor = sql.queryForObject("""
                    INSERT INTO users (username,email,full_name,password_hash)
                    VALUES ('phase-e-editor','phase-e-editor@test.invalid','SEO editor','test-only') RETURNING id
                    """, Long.class);
            long lessonId = sql.queryForObject(
                    "SELECT id FROM lessons WHERE lesson_code='les-25'", Long.class);
            List<Long> originalIds = pageIds(sql, lessonId);
            long firstId = originalIds.get(0);
            sql.update("INSERT INTO user_lesson_progress (user_id,lesson_id,status,pages_read) "
                    + "VALUES (?, ?, 'IN_PROGRESS', 1)", actor, lessonId);
            long imageId = sql.queryForObject("""
                    INSERT INTO lesson_media_assets
                        (lesson_id,storage_key,storage_provider,original_filename,mime_type,size_bytes,status)
                    VALUES (?, 'lessons/les-25/phase-e.png', 'LOCAL', 'phase-e.png',
                            'image/png', 1, 'ACTIVE') RETURNING id
                    """, Long.class, lessonId);
            sql.update("UPDATE lesson_pages SET image_asset_id=? WHERE id=?", imageId, firstId);
            sql.update("""
                    INSERT INTO lesson_versions (lesson_id,version_number,document,source,change_note)
                    SELECT ?, 2, jsonb_set(document,'{pages,0,imageAssetId}',to_jsonb(?::bigint)),
                           'CMS', 'isolated image publication'
                    FROM lesson_versions WHERE lesson_id=? AND version_number=1
                    """, lessonId, imageId, lessonId);

            assertThat(publicLessons.getLessonByIdOrCode("les-25").publishedSeo()).isEmpty();
            var draft = admin.getOrCreateDraft("les-25", actor);
            ObjectNode cmsDocument = (ObjectNode) mapper.valueToTree(draft.document());
            ((ObjectNode) cmsDocument.at("/seo/nl")).put("title", "Gepubliceerde SEO-titel");
            ((ObjectNode) cmsDocument.at("/seo/nl")).put("description", "Nederlandse metaomschrijving.");
            var saved = admin.saveDraft("les-25", draft.revision(),
                    asDocument(mapper, cmsDocument), actor);
            assertThat(publicLessons.getLessonByIdOrCode("les-25").publishedSeo()).isEmpty();
            var cmsVersion = admin.publishDraft("les-25", saved.revision(),
                    "Approved Dutch SEO", actor);
            assertThat(cmsVersion.versionNumber()).isEqualTo(3);
            assertThat(cmsVersion.source()).isEqualTo("CMS");
            var publicAfterCms = publicLessons.getLessonByIdOrCode("les-25");
            assertThat(publicAfterCms.publishedSeo().get("nl"))
                    .containsEntry("title", "Gepubliceerde SEO-titel")
                    .containsEntry("description", "Nederlandse metaomschrijving.");
            assertThat(publicAfterCms.publishedSeo()).doesNotContainKey("ar");
            assertThat(mapper.valueToTree(publicAfterCms).has("publishedDocument")).isFalse();
            assertThat(mapper.valueToTree(publicAfterCms).has("draft")).isFalse();

            Map<String, Object> expected = admin.getLesson("les-25").publishedDocument();
            ObjectNode releasedDocument = (ObjectNode) mapper.valueToTree(expected);
            ((ObjectNode) releasedDocument.at("/seo/fr")).put("title", "Titre SEO publié");
            ((ObjectNode) releasedDocument.at("/seo/fr")).put("description", "Description française publiée.");
            ((ObjectNode) releasedDocument.at("/seo/ar")).put("description", "وصف عربي منشور.");
            var release = admin.publishContentRelease("les-25", 3, expected,
                    asDocument(mapper, releasedDocument), "Approved multilingual SEO");
            assertThat(release.versionNumber()).isEqualTo(4);
            assertThat(release.source()).isEqualTo("CONTENT_RELEASE");
            var publicAfterRelease = publicLessons.getLessonByIdOrCode("les-25");
            assertThat(publicAfterRelease.publishedSeo().get("nl"))
                    .containsEntry("title", "Gepubliceerde SEO-titel");
            assertThat(publicAfterRelease.publishedSeo().get("fr"))
                    .containsEntry("title", "Titre SEO publié");
            assertThat(publicAfterRelease.publishedSeo().get("ar"))
                    .containsEntry("description", "وصف عربي منشور.");
            assertThat(sql.queryForObject("SELECT document->'seo'->'fr'->>'title' FROM lesson_versions "
                    + "WHERE lesson_id=? AND version_number=3", String.class, lessonId)).isNull();
            assertThat(pageIds(sql, lessonId)).containsExactlyElementsOf(originalIds);
            assertThat(sql.queryForObject("SELECT image_asset_id FROM lesson_pages WHERE id=?",
                    Long.class, firstId)).isEqualTo(imageId);
            assertThat(sql.queryForObject("SELECT count(*) FROM user_lesson_progress "
                    + "WHERE user_id=? AND lesson_id=?", Long.class, actor, lessonId)).isOne();

            Map<String, Object> current = admin.getLesson("les-25").publishedDocument();
            ObjectNode failedDocument = (ObjectNode) mapper.valueToTree(current);
            ((ObjectNode) failedDocument.at("/seo/en")).put("title", "Should roll back");
            sql.execute("""
                    CREATE FUNCTION phase_e_reject_version() RETURNS trigger AS $$
                    BEGIN RAISE EXCEPTION 'simulated SEO version failure'; END;
                    $$ LANGUAGE plpgsql
                    """);
            sql.execute("""
                    CREATE TRIGGER phase_e_reject_version BEFORE INSERT ON lesson_versions
                    FOR EACH ROW EXECUTE FUNCTION phase_e_reject_version()
                    """);
            assertThatThrownBy(() -> admin.publishContentRelease("les-25", 4, current,
                    asDocument(mapper, failedDocument), "must roll back"))
                    .isInstanceOf(RuntimeException.class);
            assertThat(publicLessons.getLessonByIdOrCode("les-25").publishedSeo())
                    .doesNotContainKey("en");
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_versions WHERE lesson_id=?",
                    Long.class, lessonId)).isEqualTo(4);
            sql.execute("DROP TRIGGER phase_e_reject_version ON lesson_versions");

            sql.update("UPDATE lesson_pages SET content_nl='Unexpected public edit' WHERE id=?", firstId);
            assertThat(publicLessons.getLessonByIdOrCode("les-25").publishedSeo()).isEmpty();
            assertThat(sql.queryForObject("SELECT content_nl FROM lesson_pages WHERE id=?",
                    String.class, firstId)).isEqualTo("Unexpected public edit");
            sql.update("UPDATE lesson_pages SET content_nl=(SELECT document->'pages'->0->'content'->>'nl' "
                    + "FROM lesson_versions WHERE lesson_id=? AND version_number=4) WHERE id=?",
                    lessonId, firstId);

            var validationDraft = admin.getOrCreateDraft("les-25", actor);
            for (String invalid : List.of("<b>HTML</b>", " ", "x".repeat(201))) {
                ObjectNode invalidDocument = (ObjectNode) mapper.valueToTree(validationDraft.document());
                ((ObjectNode) invalidDocument.at("/seo/en")).put("title", invalid);
                assertThatThrownBy(() -> admin.saveDraft("les-25", validationDraft.revision(),
                        asDocument(mapper, invalidDocument), actor))
                        .isInstanceOf(IllegalArgumentException.class);
            }
            ObjectNode unsupported = (ObjectNode) mapper.valueToTree(validationDraft.document());
            ((ObjectNode) unsupported.path("seo")).putObject("de").put("title", "Nicht erlaubt");
            assertThatThrownBy(() -> admin.saveDraft("les-25", validationDraft.revision(),
                    asDocument(mapper, unsupported), actor))
                    .isInstanceOf(IllegalArgumentException.class);

            long legacyLessonId = sql.queryForObject(
                    "SELECT id FROM lessons WHERE lesson_code='les-24'", Long.class);
            sql.update("""
                    INSERT INTO lesson_versions (lesson_id,version_number,document,source,change_note)
                    SELECT ?, 2, document - 'seo', 'CMS', 'legacy without SEO'
                    FROM lesson_versions WHERE lesson_id=? AND version_number=1
                    """, legacyLessonId, legacyLessonId);
            assertThat(publicLessons.getLessonByIdOrCode("les-24").publishedSeo()).isEmpty();
            var legacyDraft = admin.getOrCreateDraft("les-24", actor);
            assertThat(mapper.valueToTree(legacyDraft.document()).at("/seo/nl").isObject()).isTrue();
            assertThat(sql.queryForObject("SELECT jsonb_exists(document, 'seo') FROM lesson_versions "
                    + "WHERE lesson_id=? AND version_number=2", Boolean.class, legacyLessonId)).isFalse();
        }
    }

    private static String concurrentRelease(AdminLessonService admin, ObjectMapper mapper,
            Map<String, Object> expected, ObjectNode approved, CountDownLatch ready,
            CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            admin.publishContentRelease("les-25", 1, expected,
                    asDocument(mapper, approved), "concurrent release");
            return "PUBLISHED";
        } catch (org.springframework.web.server.ResponseStatusException conflict) {
            return "CONFLICT";
        }
    }

    private static List<Long> pageIds(JdbcTemplate jdbc, long lessonId) {
        return jdbc.queryForList("SELECT id FROM lesson_pages WHERE lesson_id=? ORDER BY page_number",
                Long.class, lessonId);
    }

    @Test
    void v68ShapedVersionWithoutImageFieldStaysEditableAndPublishable() {
        String databaseName = "v68_shaped_version";
        jdbc.execute("CREATE DATABASE " + databaseName);
        try (ConfigurableApplicationContext isolated = startContext(jdbcUrl(databaseName), true)) {
            JdbcTemplate sql = isolated.getBean(JdbcTemplate.class);
            AdminLessonService admin = isolated.getBean(AdminLessonService.class);
            LessonImportService isolatedImporter = isolated.getBean(LessonImportService.class);
            ObjectMapper mapper = isolated.getBean(ObjectMapper.class);
            long actor = sql.queryForObject("""
                    INSERT INTO users (username,email,full_name,password_hash)
                    VALUES ('v68-editor','v68-editor@test.invalid','V68 editor','test-only') RETURNING id
                    """, Long.class);
            long lessonId = sql.queryForObject(
                    "SELECT id FROM lessons WHERE lesson_code='les-25'", Long.class);
            sql.update("""
                    INSERT INTO lesson_versions (lesson_id,version_number,document,source,change_note)
                    SELECT lesson_id, 2, jsonb_set(document,'{pages}',
                               (SELECT jsonb_agg(page - 'imageAssetId' - 'pageId' ORDER BY position)
                                FROM jsonb_array_elements(document->'pages')
                                     WITH ORDINALITY AS pages(page, position))),
                           'CMS', 'V68-shaped document'
                    FROM lesson_versions WHERE lesson_id=? AND version_number=1
                    """, lessonId);

            assertThat(isolatedImporter.bootstrapFromClasspath().errors())
                    .noneSatisfy(error -> assertThat(error).contains("les-25"));

            var draft = admin.getOrCreateDraft("les-25", actor);
            ObjectNode edited = (ObjectNode) mapper.valueToTree(draft.document());
            assertThat(edited.at("/pages/0/imageAssetId").isNull()).isTrue();
            ((ObjectNode) edited.at("/pages/0/title")).put("en", "Edited from a V68 version");
            var saved = admin.saveDraft("les-25", draft.revision(), asDocument(mapper, edited), actor);
            assertThat(admin.publishDraft("les-25", saved.revision(), "first CMS edit", actor)
                    .versionNumber()).isEqualTo(3);
        }
    }

    @Test
    void legacyContentReleaseRetryReturnsSameVersion() {
        String databaseName = "phase_f_legacy_retry";
        jdbc.execute("CREATE DATABASE " + databaseName);

        try (ConfigurableApplicationContext isolated =
                startContext(jdbcUrl(databaseName), true)) {

            JdbcTemplate sql = isolated.getBean(JdbcTemplate.class);
            AdminLessonService admin =
                    isolated.getBean(AdminLessonService.class);
            ObjectMapper mapper = isolated.getBean(ObjectMapper.class);

            long lessonId = sql.queryForObject(
                    "SELECT id FROM lessons WHERE lesson_code='les-25'",
                    Long.class);

            List<Long> originalIds = pageIds(sql, lessonId);

            sql.update("""
                    INSERT INTO lesson_versions
                        (lesson_id, version_number, document, source, change_note)
                    SELECT lesson_id, 2,
                        jsonb_set(document, '{pages}',
                            (SELECT jsonb_agg(
                                page - 'pageId' - 'imageAssetId'
                                ORDER BY position)
                             FROM jsonb_array_elements(document->'pages')
                             WITH ORDINALITY AS pages(page, position))),
                        'CMS', 'Legacy content release test'
                    FROM lesson_versions
                    WHERE lesson_id=? AND version_number=1
                    """, lessonId);

            Map<String, Object> expected =
                    admin.getLesson("les-25").publishedDocument();

            ObjectNode approvedNode =
                    (ObjectNode) mapper.valueToTree(expected);

            assertThat(approvedNode.at("/pages/0").has("pageId"))
                    .isFalse();

            assertThatThrownBy(() -> admin.publishContentRelease(
                    "les-25", 2, expected, expected, "Legacy no-op"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                    .hasMessageContaining("Content release has no changes");
            assertThat(sql.queryForObject(
                    "SELECT count(*) FROM lesson_versions WHERE lesson_id=?",
                    Long.class, lessonId)).isEqualTo(2);

            ((ObjectNode) approvedNode.at("/pages/0/title"))
                    .put("en", "Approved legacy content release");

            Map<String, Object> approved =
                    asDocument(mapper, approvedNode);

            var firstRelease = admin.publishContentRelease(
                    "les-25", 2, expected, approved,
                    "Approved legacy release");

            assertThat(firstRelease.versionNumber()).isEqualTo(3);
            assertThat(firstRelease.source())
                    .isEqualTo("CONTENT_RELEASE");

            var repeatedRelease = admin.publishContentRelease(
                    "les-25", 2, expected, approved,
                    "Approved legacy release");

            assertThat(repeatedRelease.id())
                    .isEqualTo(firstRelease.id());

            assertThat(repeatedRelease.versionNumber())
                    .isEqualTo(3);

            ObjectNode different = approvedNode.deepCopy();
            ((ObjectNode) different.at("/pages/0/title"))
                    .put("en", "Different legacy release");
            assertThatThrownBy(() -> admin.publishContentRelease(
                    "les-25", 2, expected, asDocument(mapper, different),
                    "Different release"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
            assertThat(admin.getLesson("les-25").publishedDocument())
                    .isNotEqualTo(expected);
            assertThat(sql.queryForObject(
                    "SELECT document->'pages'->0->>'pageId' FROM lesson_versions "
                            + "WHERE lesson_id=? AND version_number=2",
                    String.class, lessonId)).isNull();

            assertThat(sql.queryForObject(
                    "SELECT count(*) FROM lesson_versions WHERE lesson_id=?",
                    Long.class, lessonId))
                    .isEqualTo(3);

            assertThat(pageIds(sql, lessonId))
                    .containsExactlyElementsOf(originalIds);
        }
    }

    @Test
    void controlledReconciliationAdoptsOnlyReviewedPublicContentAndPreservesHistory() {
        String databaseName = "phase_f_reconcile";
        jdbc.execute("CREATE DATABASE " + databaseName);
        try (ConfigurableApplicationContext isolated = startContext(jdbcUrl(databaseName), true)) {
            JdbcTemplate sql = isolated.getBean(JdbcTemplate.class);
            AdminLessonService admin = isolated.getBean(AdminLessonService.class);
            LessonService publicLessons = isolated.getBean(LessonService.class);
            ObjectMapper mapper = isolated.getBean(ObjectMapper.class);
            long lessonId = sql.queryForObject(
                    "SELECT id FROM lessons WHERE lesson_code='les-25'", Long.class);
            List<Long> originalIds = pageIds(sql, lessonId);
            long firstId = originalIds.get(0);
            long actor = sql.queryForObject("""
                    INSERT INTO users (username,email,full_name,password_hash)
                    VALUES ('phase-f-editor','phase-f-editor@test.invalid','Phase F editor','test-only') RETURNING id
                    """, Long.class);
            sql.update("INSERT INTO user_lesson_progress (user_id,lesson_id,status,pages_read) "
                    + "VALUES (?, ?, 'IN_PROGRESS', 1)", actor, lessonId);
            long imageId = sql.queryForObject("""
                    INSERT INTO lesson_media_assets
                        (lesson_id,storage_key,storage_provider,original_filename,mime_type,size_bytes,status)
                    VALUES (?, 'lessons/les-25/phase-f.png', 'LOCAL', 'phase-f.png',
                            'image/png', 1, 'ACTIVE') RETURNING id
                    """, Long.class, lessonId);
            ObjectNode baseline = mapper.valueToTree(admin.getLesson("les-25").publishedDocument());
            ObjectNode reviewedLive = mapper.createObjectNode();
            reviewedLive.set("lesson", baseline.path("lesson").deepCopy());
            reviewedLive.set("pages", baseline.path("pages").deepCopy());
            ((ObjectNode) reviewedLive.at("/lesson/title")).put("nl", "Reviewed public title");
            ((ObjectNode) reviewedLive.at("/pages/0/content")).put("en", "Reviewed public content");
            ((ObjectNode) reviewedLive.at("/pages/0")).put("imageAssetId", imageId);
            sql.update("""
                    INSERT INTO lesson_versions (lesson_id,version_number,document,source,change_note)
                    SELECT lesson_id, 2, jsonb_set(document,'{pages}',
                        (SELECT jsonb_agg(page - 'pageId' ORDER BY position)
                         FROM jsonb_array_elements(document->'pages')
                              WITH ORDINALITY AS pages(page, position)))
                        || '{"historicalMarker":"preserve this"}'::jsonb,
                        'CMS', 'isolated historical snapshot'
                    FROM lesson_versions WHERE lesson_id=? AND version_number=1
                    """, lessonId);
            var draft = admin.getOrCreateDraft("les-25", actor);
            Map<String, Object> expected = admin.getLesson("les-25").publishedDocument();
            String historyBefore = sql.queryForObject("SELECT document::text FROM lesson_versions "
                    + "WHERE lesson_id=? AND version_number=2", String.class, lessonId);
            sql.update("UPDATE lessons SET title_nl='Reviewed public title' WHERE id=?", lessonId);
            sql.update("UPDATE lesson_pages SET content_en='Reviewed public content', image_asset_id=? WHERE id=?",
                    imageId, firstId);
            ObjectNode seo = mapper.createObjectNode();
            for (String language : List.of("ar", "nl", "fr", "en")) {
                seo.putObject(language);
            }
            ((ObjectNode) seo.path("nl")).put("title", "Reviewed Dutch SEO title");
            Map<String, Object> approvedSeo = asDocument(mapper, seo);
            Map<String, Object> reviewed = asDocument(mapper, reviewedLive);
            assertThatThrownBy(() -> admin.reconcileContentRelease("les-25", 2, expected, reviewed,
                    approvedSeo, "reviewed divergence"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                    .hasMessageContaining("draft");
            assertThat(sql.queryForObject("SELECT revision FROM lesson_drafts WHERE lesson_id=?",
                    Long.class, lessonId)).isEqualTo(draft.revision());
            sql.update("DELETE FROM lesson_drafts WHERE lesson_id=?", lessonId);

            assertThatThrownBy(() -> admin.publishContentRelease("les-25", 2, expected, expected,
                    "normal release must still reject divergence"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                    .hasMessageContaining("differs from current public content");
            ObjectNode staleLive = reviewedLive.deepCopy();
            ((ObjectNode) staleLive.at("/pages/0/content")).put("en", "Wrong reviewed content");
            assertThatThrownBy(() -> admin.reconcileContentRelease("les-25", 2, expected,
                    asDocument(mapper, staleLive), approvedSeo, "reviewed divergence"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                    .hasMessageContaining("Reviewed public lesson content changed");
            ObjectNode staleBase = mapper.valueToTree(expected);
            staleBase.put("historicalMarker", "wrong historical snapshot");
            assertThatThrownBy(() -> admin.reconcileContentRelease("les-25", 2,
                    asDocument(mapper, staleBase), reviewed, approvedSeo, "reviewed divergence"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                    .hasMessageContaining("Reviewed published document changed");
            ObjectNode wrongPage = reviewedLive.deepCopy();
            ((ObjectNode) wrongPage.at("/pages/0")).put("pageId", Long.MAX_VALUE);
            assertThatThrownBy(() -> admin.reconcileContentRelease("les-25", 2, expected,
                    asDocument(mapper, wrongPage), approvedSeo, "reviewed divergence"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
            ObjectNode invalidSeo = seo.deepCopy();
            ((ObjectNode) invalidSeo.path("nl")).put("title", "<b>invalid</b>");
            assertThatThrownBy(() -> admin.reconcileContentRelease("les-25", 2, expected, reviewed,
                    asDocument(mapper, invalidSeo), "reviewed divergence"))
                    .isInstanceOf(IllegalArgumentException.class);

            String lessonBefore = sql.queryForObject("SELECT to_jsonb(l)::text FROM lessons l WHERE id=?",
                    String.class, lessonId);
            String pagesBefore = sql.queryForObject("SELECT jsonb_agg(to_jsonb(p) ORDER BY page_number)::text "
                    + "FROM lesson_pages p WHERE lesson_id=?", String.class, lessonId);
            String progressBefore = sql.queryForObject("SELECT jsonb_agg(to_jsonb(p) ORDER BY id)::text "
                    + "FROM user_lesson_progress p WHERE lesson_id=?", String.class, lessonId);
            sql.execute("""
                    CREATE FUNCTION phase_f_reject_version() RETURNS trigger AS $$
                    BEGIN RAISE EXCEPTION 'simulated reconciliation version failure'; END;
                    $$ LANGUAGE plpgsql
                    """);
            sql.execute("""
                    CREATE TRIGGER phase_f_reject_version BEFORE INSERT ON lesson_versions
                    FOR EACH ROW EXECUTE FUNCTION phase_f_reject_version()
                    """);
            assertThatThrownBy(() -> admin.reconcileContentRelease("les-25", 2, expected, reviewed,
                    approvedSeo, "reviewed divergence")).isInstanceOf(RuntimeException.class);
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_versions WHERE lesson_id=?",
                    Long.class, lessonId)).isEqualTo(2);
            sql.execute("DROP TRIGGER phase_f_reject_version ON lesson_versions");

            var released = admin.reconcileContentRelease("les-25", 2, expected, reviewed,
                    approvedSeo, "reviewed divergence");
            assertThat(released.versionNumber()).isEqualTo(3);
            assertThat(released.source()).isEqualTo("CONTENT_RELEASE");
            assertThat(admin.reconcileContentRelease("les-25", 2, expected, reviewed,
                    approvedSeo, "reviewed divergence").id()).isEqualTo(released.id());
            ObjectNode otherSeo = seo.deepCopy();
            ((ObjectNode) otherSeo.path("nl")).put("title", "Different SEO title");
            assertThatThrownBy(() -> admin.reconcileContentRelease("les-25", 2, expected, reviewed,
                    asDocument(mapper, otherSeo), "reviewed divergence"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
            assertThat(admin.getLesson("les-25").publishedDocument())
                    .containsEntry("historicalMarker", "preserve this");
            assertThat(publicLessons.getLessonByIdOrCode("les-25").publishedSeo().get("nl"))
                    .containsEntry("title", "Reviewed Dutch SEO title");
            assertThat(sql.queryForObject("SELECT document::text FROM lesson_versions "
                    + "WHERE lesson_id=? AND version_number=2", String.class, lessonId))
                    .isEqualTo(historyBefore);
            assertThat(sql.queryForObject("SELECT count(*) FROM lesson_versions WHERE lesson_id=?",
                    Long.class, lessonId)).isEqualTo(3);
            assertThat(sql.queryForObject("SELECT to_jsonb(l)::text FROM lessons l WHERE id=?",
                    String.class, lessonId)).isEqualTo(lessonBefore);
            assertThat(sql.queryForObject("SELECT jsonb_agg(to_jsonb(p) ORDER BY page_number)::text "
                    + "FROM lesson_pages p WHERE lesson_id=?", String.class, lessonId)).isEqualTo(pagesBefore);
            assertThat(sql.queryForObject("SELECT jsonb_agg(to_jsonb(p) ORDER BY id)::text "
                    + "FROM user_lesson_progress p WHERE lesson_id=?", String.class, lessonId)).isEqualTo(progressBefore);
            assertThat(pageIds(sql, lessonId)).containsExactlyElementsOf(originalIds);
            Map<String, Object> current = admin.getLesson("les-25").publishedDocument();
            assertThatThrownBy(() -> admin.reconcileContentRelease("les-25", 3, current, reviewed,
                    approvedSeo, "unnecessary reconciliation"))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                    .hasMessageContaining("already consistent");
            assertThat(admin.getOrCreateDraft("les-25", actor).baseVersionNumber()).isEqualTo(3);
        }
    }

    /**
     * Opt-in rehearsal against an offline copy of the owner's local backup.
     * Both paths must point to local files. Never uses the running app database.
     */
    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(
            named = "RIJVIA_REHEARSAL_DUMP", matches = ".+")
    void reconcileFourReviewedLessonsOnRestoredBackup() throws Exception {
        var dump = java.nio.file.Path.of(System.getenv("RIJVIA_REHEARSAL_DUMP"));
        var snapshot = java.nio.file.Path.of(System.getenv("RIJVIA_REHEARSAL_SNAPSHOT"));
        assertThat(java.nio.file.Files.isRegularFile(dump)).isTrue();
        assertThat(java.nio.file.Files.isRegularFile(snapshot)).isTrue();
        String databaseName = "phase_f_real_rehearsal";
        // jdbc is supplied by the class's Testcontainers DynamicPropertySource.
        if (!"readyroad_local".equals(POSTGRES.getUsername())) {
            jdbc.execute("CREATE ROLE readyroad_local NOLOGIN");
        }
        jdbc.execute("CREATE ROLE rijvia_local_readonly NOLOGIN");
        jdbc.execute("CREATE DATABASE " + databaseName);
        POSTGRES.copyFileToContainer(org.testcontainers.utility.MountableFile.forHostPath(
                dump.toAbsolutePath().toString()), "/tmp/rijvia-rehearsal.dump");
        var restore = POSTGRES.execInContainer("pg_restore", "-U", POSTGRES.getUsername(),
                "-d", databaseName, "--exit-on-error", "--single-transaction",
                "/tmp/rijvia-rehearsal.dump");
        assertThat(restore.getExitCode()).as("isolated pg_restore: %s", restore.getStderr()).isZero();

        // The restored archive predates commit 9f0f66f. Reconcile only the two
        // independently reviewed checksum changes on this disposable database.
        String rehearsalUrl = jdbcUrl(databaseName);
        JdbcTemplate restored = new JdbcTemplate(new DriverManagerDataSource(
                rehearsalUrl, POSTGRES.getUsername(), POSTGRES.getPassword()));
        assertThat(restored.queryForObject("SELECT current_database()", String.class))
                .isEqualTo("phase_f_real_rehearsal");
        assertThat(restored.queryForObject("SELECT count(*) FROM readyroad.flyway_schema_history "
                + "WHERE NOT success", Long.class)).isZero();
        assertThat(restored.queryForObject("SELECT version FROM readyroad.flyway_schema_history "
                + "ORDER BY installed_rank DESC LIMIT 1", String.class)).isEqualTo("83");
        assertThat(restored.queryForObject("SELECT checksum FROM readyroad.flyway_schema_history "
                + "WHERE version='76' AND success", Integer.class)).isEqualTo(429629688);
        assertThat(restored.queryForObject("SELECT checksum FROM readyroad.flyway_schema_history "
                + "WHERE version='77' AND success", Integer.class)).isEqualTo(-97791410);

        // Check the V76/V77 postconditions before changing migration metadata.
        assertThat(restored.queryForObject("SELECT count(*) FROM information_schema.columns "
                + "WHERE table_schema='readyroad' AND table_name='lesson_pages' "
                + "AND column_name LIKE 'bullet_points%'", Long.class)).isZero();
        for (String table : List.of("lesson_drafts", "lesson_versions")) {
            assertThat(restored.queryForObject("SELECT count(*) FROM readyroad." + table
                    + " WHERE jsonb_path_exists(document, '$.pages[*].bulletPoints')", Long.class)).isZero();
        }
        assertThat(restored.queryForObject("SELECT count(*) FROM readyroad.lesson_media_assets "
                + "WHERE storage_provider='LOCAL'", Long.class)).isZero();
        assertThat(restored.queryForObject("SELECT count(*) FROM readyroad.lesson_media_assets "
                + "WHERE storage_provider='OBJECT_STORAGE'", Long.class)).isEqualTo(54);
        assertThat(restored.queryForObject("SELECT count(*) FROM readyroad.article_image_assets "
                + "WHERE original_storage_path LIKE 'archive/%'", Long.class)).isZero();
        assertThat(restored.queryForObject("SELECT count(*) FROM readyroad.article_image_assets "
                + "WHERE original_storage_path LIKE 'originals/articles/%'", Long.class)).isEqualTo(8);
        var signPaths = Map.of(
                "A39", "/images/signs/danger_signs/A39 Twee richtingsverkeer toegelaten na een stuk eenrichtingsverkeer.png",
                "D3a", "/images/signs/mandatory_signs/D3a Verplicht een van de pijlen te volgen.png",
                "D3b", "/images/signs/mandatory_signs/D3b Verplicht een van de pijlen te volgen.png");
        for (var sign : signPaths.entrySet()) {
            assertThat(restored.queryForObject("SELECT image_path FROM readyroad.road_signs WHERE sign_code=?",
                    String.class, sign.getKey())).isEqualTo(sign.getValue());
        }

        Flyway rehearsalFlyway = Flyway.configure()
                .dataSource(rehearsalUrl, POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration-postgresql")
                .schemas("readyroad")
                .defaultSchema("readyroad")
                .ignoreMigrationPatterns(new String[0])
                .load();
        var validation = rehearsalFlyway.validateWithResult();
        assertThat(validation.validationSuccessful).isFalse();
        assertThat(validation.invalidMigrations).hasSize(2);
        assertThat(validation.invalidMigrations.stream().map(m -> m.version).toList())
                .containsExactlyInAnyOrder("76", "77");
        for (var mismatch : validation.invalidMigrations) {
            assertThat(mismatch.errorDetails.errorCode.toString()).isEqualTo("CHECKSUM_MISMATCH");
            String applied = mismatch.version.equals("76") ? "429629688" : "-97791410";
            String resolved = mismatch.version.equals("76") ? "487893850" : "-1794440846";
            assertThat(mismatch.errorDetails.errorMessage)
                    .contains("Applied to database : " + applied, "Resolved locally    : " + resolved);
        }
        String expectedHistory = restored.queryForObject("""
                SELECT jsonb_agg(CASE version
                    WHEN '76' THEN jsonb_set(to_jsonb(h), '{checksum}', to_jsonb(487893850))
                    WHEN '77' THEN jsonb_set(to_jsonb(h), '{checksum}', to_jsonb(-1794440846))
                    ELSE to_jsonb(h) END ORDER BY installed_rank)::text
                FROM readyroad.flyway_schema_history h
                """, String.class);
        rehearsalFlyway.repair();
        assertThat(restored.queryForObject("SELECT jsonb_agg(to_jsonb(h) ORDER BY installed_rank)::text "
                + "FROM readyroad.flyway_schema_history h", String.class)).isEqualTo(expectedHistory);
        rehearsalFlyway.validate();
        System.out.println("F3 REHEARSAL FLYWAY VERIFIED: only V76/V77 checksum metadata aligned; validation enabled");

        try (ConfigurableApplicationContext isolated = startContext(jdbcUrl(databaseName), false)) {
            JdbcTemplate sql = isolated.getBean(JdbcTemplate.class);
            AdminLessonService admin = isolated.getBean(AdminLessonService.class);
            ObjectMapper mapper = isolated.getBean(ObjectMapper.class);
            var reviewed = mapper.readTree(snapshot.toFile());
            assertThat(reviewed.isArray()).isTrue();
            assertThat(reviewed.size()).isEqualTo(4);
            assertThat(sql.queryForObject("SELECT current_database()", String.class)).isEqualTo(databaseName);
            assertThat(sql.queryForObject("SELECT version FROM readyroad.flyway_schema_history "
                    + "WHERE success=true ORDER BY installed_rank DESC LIMIT 1", String.class)).isEqualTo("83");
            String target = "('les-1','les-2','les-3','les-4')";
            assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.lessons WHERE lesson_code IN "
                    + target, Long.class)).isEqualTo(4);
            String ids = "(SELECT id FROM readyroad.lessons WHERE lesson_code IN " + target + ")";
            assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.lesson_pages WHERE lesson_id IN "
                    + ids, Long.class)).isEqualTo(17);
            assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.user_lesson_progress WHERE lesson_id IN "
                    + ids, Long.class)).isEqualTo(70);
            assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.lesson_versions WHERE lesson_id IN "
                    + ids, Long.class)).isEqualTo(22);
            assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.lesson_drafts WHERE lesson_id IN "
                    + ids, Long.class)).isZero();

            // Capture full rows, not just counts, so even timestamp changes fail.
            var unchangedQueries = List.of(
                    "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM readyroad.lessons t",
                    "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM readyroad.lesson_pages t",
                    "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM readyroad.user_lesson_progress t",
                    "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM readyroad.lesson_media_assets t",
                    "SELECT jsonb_agg(to_jsonb(t) ORDER BY lesson_id)::text FROM readyroad.lesson_drafts t",
                    "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM readyroad.lesson_versions t WHERE lesson_id NOT IN " + ids,
                    "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM readyroad.lesson_versions t WHERE lesson_id IN " + ids
                            + " AND version_number <= CASE WHEN lesson_id IN (2,5) THEN 6 ELSE 5 END");
            var before = unchangedQueries.stream().map(q -> sql.queryForObject(q, String.class)).toList();
            var tx = new org.springframework.transaction.support.TransactionTemplate(
                    isolated.getBean(org.springframework.transaction.PlatformTransactionManager.class));
            var firstIds = new java.util.ArrayList<Long>();
            var expectedCodes = List.of("les-1", "les-2", "les-3", "les-4");
            var expectedVersions = List.of(6, 5, 5, 6);
            var expectedLessonIds = List.of(2L, 3L, 4L, 5L);
            // Run all four operations atomically. A mismatch on any lesson rolls back all four.
            for (int attempt = 0; attempt < 2; attempt++) {
                final boolean retry = attempt == 1;
                tx.executeWithoutResult(status -> {
                    for (int i = 0; i < reviewed.size(); i++) {
                        var entry = reviewed.get(i);
                        var raw = entry.path("lesson");
                        String code = raw.path("lesson_code").asText();
                        int version = entry.path("latestVersion").path("versionNumber").asInt();
                        assertThat(code).isEqualTo(expectedCodes.get(i));
                        assertThat(version).isEqualTo(expectedVersions.get(i));
                        assertThat(raw.path("id").asLong()).isEqualTo(expectedLessonIds.get(i));
                        assertThat(entry.path("latestVersion").path("source").asText()).isEqualTo("CMS");
                        ObjectNode expected = (ObjectNode) entry.path("latestVersion").path("document");
                        ObjectNode live = mapper.createObjectNode();
                        ObjectNode lesson = live.putObject("lesson");
                        lesson.set("lessonCode", raw.get("lesson_code"));
                        lesson.set("icon", raw.get("icon"));
                        lesson.set("displayOrder", raw.get("display_order"));
                        lesson.set("estimatedMinutes", raw.get("estimated_minutes"));
                        lesson.set("isActive", raw.get("is_active"));
                        for (String field : List.of("title", "description")) {
                            ObjectNode localized = lesson.putObject(field);
                            for (String language : List.of("ar", "nl", "fr", "en")) {
                                localized.set(language, raw.get(field + "_" + language));
                            }
                        }
                        ArrayNode pages = live.putArray("pages");
                        for (var rawPage : entry.path("pages")) {
                            ObjectNode page = pages.addObject();
                            page.set("pageId", rawPage.get("id"));
                            page.set("pageNumber", rawPage.get("page_number"));
                            page.set("imageAssetId", rawPage.get("image_asset_id"));
                            for (String field : List.of("title", "content")) {
                                ObjectNode localized = page.putObject(field);
                                for (String language : List.of("ar", "nl", "fr", "en")) {
                                    localized.set(language, rawPage.get(field + "_" + language));
                                }
                            }
                        }
                        // Rehearsal only: preserve the prior SEO exactly, no invented metadata.
                        ObjectNode seo = (ObjectNode) expected.path("seo");
                        var released = admin.reconcileContentRelease(code, version,
                                asDocument(mapper, expected), asDocument(mapper, live),
                                asDocument(mapper, seo), "Phase F3 reviewed local snapshot");
                        assertThat(released.versionNumber()).isEqualTo(version + 1);
                        assertThat(released.source()).isEqualTo("CONTENT_RELEASE");
                        if (retry) {
                            assertThat(released.id()).isEqualTo(firstIds.get(i));
                        } else {
                            firstIds.add(released.id());
                        }
                        System.out.println("F3 REHEARSAL " + code + " V" + released.versionNumber()
                                + (retry ? " RETRY SAME ID" : " CONTENT_RELEASE"));
                    }
                });
            }
            for (int i = 0; i < unchangedQueries.size(); i++) {
                assertThat(sql.queryForObject(unchangedQueries.get(i), String.class))
                        .as("unchanged row snapshot %s", i).isEqualTo(before.get(i));
            }
            assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.lesson_versions WHERE lesson_id IN "
                    + ids, Long.class)).isEqualTo(26);
            assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.lesson_versions WHERE lesson_id IN "
                    + ids + " AND source='CONTENT_RELEASE'", Long.class)).isEqualTo(4);
            System.out.println("F3 REHEARSAL VERIFIED: 4 releases, 17 unchanged pages, 70 unchanged progress records, 22 unchanged historical versions, retry unchanged");
        }
    }

    /**
     * Explicit, local-only maintenance entry point; never executed by Maven tests
     * or by the production application. Run in readyroad-postgres's network namespace.
     */
    public static void main(String[] args) throws Exception {
        if (args.length != 1 || !(args[0].equals("CHECK") || args[0].equals("COMMIT-LES-1-TO-4"))) {
            throw new IllegalArgumentException("Expected CHECK or COMMIT-LES-1-TO-4");
        }
        boolean commit = args[0].equals("COMMIT-LES-1-TO-4");
        String password = System.getenv("RIJVIA_F3_PASSWORD");
        String systemId = System.getenv("RIJVIA_F3_SYSTEM_ID");
        assertThat(password).as("local PostgreSQL password supplied").isNotNull().isNotEmpty();
        assertThat(systemId).matches("[0-9]+");
        var snapshot = java.nio.file.Path.of("/review/snapshot.json");
        byte[] reviewedBytes = java.nio.file.Files.readAllBytes(snapshot);
        assertThat(java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(reviewedBytes))).isEqualTo("53974e16c45fbfaa328fe8d5815540aebf1e0e15dba63764b3eedbcb87634138");
        String url = "jdbc:postgresql://127.0.0.1:5432/readyroad_local?currentSchema=readyroad";
        String user = "readyroad_local";
        JdbcTemplate preflight = new JdbcTemplate(new DriverManagerDataSource(url, user, password));
        verifyLocalReconciliationTarget(preflight, systemId);

        try (ConfigurableApplicationContext local = new SpringApplicationBuilder(Config.class,
                LocalReconciliationValidationOnly.class)
                .profiles("postgresql").web(WebApplicationType.NONE)
                .initializers(context -> TestPropertyValues.of(
                        "spring.datasource.url=" + url,
                        "spring.datasource.driver-class-name=org.postgresql.Driver",
                        "spring.datasource.username=" + user,
                        "spring.datasource.password=" + password,
                        "spring.flyway.url=" + url,
                        "spring.flyway.user=" + user,
                        "spring.flyway.password=" + password,
                        "spring.flyway.enabled=true",
                        "spring.flyway.default-schema=readyroad",
                        "spring.flyway.schemas=readyroad",
                        "spring.flyway.locations=classpath:db/migration-postgresql",
                        "spring.flyway.clean-disabled=true",
                        "spring.flyway.create-schemas=false",
                        "spring.flyway.baseline-on-migrate=false",
                        "spring.jpa.properties.hibernate.default_schema=readyroad",
                        "spring.jpa.database-platform=org.hibernate.dialect.PostgreSQLDialect",
                        "spring.jpa.hibernate.ddl-auto=validate",
                        "spring.sql.init.mode=never",
                        "app.lessons.sync-on-startup=false").applyTo(context.getEnvironment()))
                .run()) {
            JdbcTemplate sql = local.getBean(JdbcTemplate.class);
            AdminLessonService admin = local.getBean(AdminLessonService.class);
            ObjectMapper mapper = local.getBean(ObjectMapper.class);
            var reviewed = mapper.readTree(reviewedBytes);
            assertThat(reviewed.isArray()).isTrue();
            assertThat(reviewed.size()).isEqualTo(4);
            var tx = new org.springframework.transaction.support.TransactionTemplate(
                    local.getBean(org.springframework.transaction.PlatformTransactionManager.class));
            tx.setIsolationLevel(org.springframework.transaction.TransactionDefinition.ISOLATION_REPEATABLE_READ);
            if (!commit) {
                tx.setReadOnly(true);
            }
            tx.executeWithoutResult(status -> {
                if (commit) {
                    sql.execute("SET LOCAL lock_timeout='10s'");
                    // Block concurrent edits while comparing and publishing; no row changes here.
                    sql.execute("LOCK TABLE readyroad.flyway_schema_history, readyroad.lessons, "
                            + "readyroad.lesson_pages, readyroad.lesson_versions, readyroad.lesson_drafts, "
                            + "readyroad.lesson_media_assets, readyroad.user_lesson_progress IN SHARE ROW EXCLUSIVE MODE");
                }
                verifyLocalReconciliationTarget(sql, systemId);
                String target = "('les-1','les-2','les-3','les-4')";
                String ids = "(SELECT id FROM readyroad.lessons WHERE lesson_code IN " + target + ")";
                assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.lessons WHERE lesson_code IN "
                        + target, Long.class)).isEqualTo(4);
                assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.lesson_pages WHERE lesson_id IN "
                        + ids, Long.class)).isEqualTo(17);
                assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.user_lesson_progress WHERE lesson_id IN "
                        + ids, Long.class)).isEqualTo(70);
                assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.lesson_drafts WHERE lesson_id IN "
                        + ids, Long.class)).isZero();
                long versionCount = sql.queryForObject("SELECT count(*) FROM readyroad.lesson_versions WHERE lesson_id IN "
                        + ids, Long.class);
                assertThat(versionCount).isIn(22L, 26L);
                boolean alreadyReleased = versionCount == 26L;
                assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.lesson_versions WHERE lesson_id IN "
                        + ids + " AND source='CONTENT_RELEASE'", Long.class)).isEqualTo(alreadyReleased ? 4 : 0);
                // Compare exact original rows and the historical base, even on a retry.
                String actual = sql.queryForObject("""
                        SELECT jsonb_agg(jsonb_build_object('lesson',to_jsonb(l),
                            'pages',(SELECT jsonb_agg(to_jsonb(p) ORDER BY p.page_number)
                                     FROM readyroad.lesson_pages p WHERE p.lesson_id=l.id),
                            'latestVersion',jsonb_build_object('versionNumber',v.version_number,
                                      'source',v.source,'document',v.document)) ORDER BY l.lesson_code)::text
                        FROM readyroad.lessons l JOIN readyroad.lesson_versions v ON v.lesson_id=l.id
                            AND v.version_number=CASE WHEN l.lesson_code IN ('les-1','les-4') THEN 6 ELSE 5 END
                        WHERE l.lesson_code IN ('les-1','les-2','les-3','les-4')
                        """, String.class);
                try {
                    assertThat(mapper.readTree(actual).equals(reviewed)).as("reviewed exact public and historical rows").isTrue();
                } catch (java.io.IOException invalidJson) {
                    throw new IllegalStateException("Cannot read current snapshot", invalidJson);
                }
                var expectedCodes = List.of("les-1", "les-2", "les-3", "les-4");
                var expectedVersions = List.of(6, 5, 5, 6);
                var expectedLessonIds = List.of(2L, 3L, 4L, 5L);
                for (int i = 0; i < expectedCodes.size(); i++) {
                    assertThat(sql.queryForObject("SELECT max(version_number) FROM readyroad.lesson_versions WHERE lesson_id=?",
                            Integer.class, expectedLessonIds.get(i))).isEqualTo(expectedVersions.get(i) + (alreadyReleased ? 1 : 0));
                }
                if (!commit) {
                    System.out.println("F3 LOCAL CHECK PASS: exact snapshot, IDs, 17 pages, 70 progress records, Flyway V83; versions=" + versionCount);
                    return;
                }
                var unchangedQueries = List.of(
                        "SELECT jsonb_agg(to_jsonb(t) ORDER BY installed_rank)::text FROM readyroad.flyway_schema_history t",
                        "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM readyroad.lessons t",
                        "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM readyroad.lesson_pages t",
                        "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM readyroad.user_lesson_progress t",
                        "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM readyroad.lesson_media_assets t",
                        "SELECT jsonb_agg(to_jsonb(t) ORDER BY lesson_id)::text FROM readyroad.lesson_drafts t",
                        "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM readyroad.lesson_versions t WHERE lesson_id NOT IN " + ids,
                        "SELECT jsonb_agg(to_jsonb(t) ORDER BY id)::text FROM readyroad.lesson_versions t WHERE lesson_id IN " + ids
                                + " AND version_number <= CASE WHEN lesson_id IN (2,5) THEN 6 ELSE 5 END");
                var before = unchangedQueries.stream().map(q -> sql.queryForObject(q, String.class)).toList();
                var firstIds = new java.util.ArrayList<Long>();
                for (int attempt = 0; attempt < 2; attempt++) {
                    for (int i = 0; i < reviewed.size(); i++) {
                        var entry = reviewed.get(i);
                        var raw = entry.path("lesson");
                        String code = raw.path("lesson_code").asText();
                        int version = entry.path("latestVersion").path("versionNumber").asInt();
                        assertThat(code).isEqualTo(expectedCodes.get(i));
                        assertThat(version).isEqualTo(expectedVersions.get(i));
                        assertThat(raw.path("id").asLong()).isEqualTo(expectedLessonIds.get(i));
                        assertThat(entry.path("latestVersion").path("source").asText()).isEqualTo("CMS");
                        ObjectNode expected = (ObjectNode) entry.path("latestVersion").path("document");
                        ObjectNode live = mapper.createObjectNode();
                        ObjectNode lesson = live.putObject("lesson");
                        lesson.set("lessonCode", raw.get("lesson_code"));
                        lesson.set("icon", raw.get("icon"));
                        lesson.set("displayOrder", raw.get("display_order"));
                        lesson.set("estimatedMinutes", raw.get("estimated_minutes"));
                        lesson.set("isActive", raw.get("is_active"));
                        for (String field : List.of("title", "description")) {
                            ObjectNode localized = lesson.putObject(field);
                            for (String language : List.of("ar", "nl", "fr", "en")) {
                                localized.set(language, raw.get(field + "_" + language));
                            }
                        }
                        ArrayNode pages = live.putArray("pages");
                        for (var rawPage : entry.path("pages")) {
                            ObjectNode page = pages.addObject();
                            page.set("pageId", rawPage.get("id"));
                            page.set("pageNumber", rawPage.get("page_number"));
                            page.set("imageAssetId", rawPage.get("image_asset_id"));
                            for (String field : List.of("title", "content")) {
                                ObjectNode localized = page.putObject(field);
                                for (String language : List.of("ar", "nl", "fr", "en")) {
                                    localized.set(language, rawPage.get(field + "_" + language));
                                }
                            }
                        }
                        ObjectNode seo = (ObjectNode) expected.path("seo");
                        var released = admin.reconcileContentRelease(code, version,
                                asDocument(mapper, expected), asDocument(mapper, live),
                                asDocument(mapper, seo), "Phase F3 reviewed local snapshot");
                        assertThat(released.versionNumber()).isEqualTo(version + 1);
                        assertThat(released.source()).isEqualTo("CONTENT_RELEASE");
                        if (attempt == 1) {
                            assertThat(released.id()).isEqualTo(firstIds.get(i));
                        } else {
                            firstIds.add(released.id());
                        }
                    }
                }
                for (int i = 0; i < unchangedQueries.size(); i++) {
                    assertThat(sql.queryForObject(unchangedQueries.get(i), String.class))
                            .as("unchanged row snapshot %s", i).isEqualTo(before.get(i));
                }
                assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.lesson_versions WHERE lesson_id IN "
                        + ids, Long.class)).isEqualTo(26);
                assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.lesson_versions WHERE lesson_id IN "
                        + ids + " AND source='CONTENT_RELEASE'", Long.class)).isEqualTo(4);
                System.out.println("F3 LOCAL TRANSACTION VERIFIED: four versions, original rows unchanged, retry same IDs");
            });
            if (commit) {
                System.out.println("F3 LOCAL COMMIT SUCCESS: les-1 V7, les-2 V6, les-3 V6, les-4 V7");
            }
        }
    }

    private static void verifyLocalReconciliationTarget(JdbcTemplate sql, String expectedSystemId) {
        assertThat(sql.queryForObject("SELECT current_database()", String.class)).isEqualTo("readyroad_local");
        assertThat(sql.queryForObject("SELECT current_user", String.class)).isEqualTo("readyroad_local");
        assertThat(sql.queryForObject("SELECT system_identifier::text FROM pg_control_system()", String.class))
                .isEqualTo(expectedSystemId);
        assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.flyway_schema_history WHERE success", Long.class)).isEqualTo(83);
        assertThat(sql.queryForObject("SELECT count(*) FROM readyroad.flyway_schema_history WHERE NOT success", Long.class)).isZero();
        assertThat(sql.queryForObject("SELECT version FROM readyroad.flyway_schema_history ORDER BY installed_rank DESC LIMIT 1",
                String.class)).isEqualTo("83");
        assertThat(sql.queryForObject("SELECT checksum FROM readyroad.flyway_schema_history WHERE version='76' AND success",
                Integer.class)).isEqualTo(487893850);
        assertThat(sql.queryForObject("SELECT checksum FROM readyroad.flyway_schema_history WHERE version='77' AND success",
                Integer.class)).isEqualTo(-1794440846);
        assertThat(sql.queryForObject("SELECT checksum FROM readyroad.flyway_schema_history WHERE version='83' AND success",
                Integer.class)).isEqualTo(-1863608959);
    }

    @org.springframework.boot.test.context.TestConfiguration(proxyBeanMethods = false)
    static class LocalReconciliationValidationOnly {
        @Bean
        org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy validateOnlyMigrationStrategy() {
            return flyway -> flyway.validate();
        }
    }

    private static Map<String, Object> asDocument(ObjectMapper mapper, ObjectNode document) {
        return mapper.convertValue(document, new TypeReference<Map<String, Object>>() {});
    }

    private long id(String lessonCode) {
        return jdbc.queryForObject("SELECT id FROM lessons WHERE lesson_code=?", Long.class, lessonCode);
    }

    private long count(String sql) {
        return jdbc.queryForObject(sql, Long.class);
    }
}
