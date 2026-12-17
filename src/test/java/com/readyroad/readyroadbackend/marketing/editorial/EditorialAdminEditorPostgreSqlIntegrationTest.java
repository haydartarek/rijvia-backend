package com.readyroad.readyroadbackend.marketing.editorial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.web.server.ResponseStatusException;
import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest
@ActiveProfiles("postgresql")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class EditorialAdminEditorPostgreSqlIntegrationTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        // The shared container outlives this context; each context gets its own database.
        var postgres = PostgresTestDatabase.container();
        String databaseUrl = PostgresTestDatabase.createDatabase();
        registry.add("spring.datasource.url", () -> databaseUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.flyway.url", () -> databaseUrl);
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
        registry.add("readyroad.marketing.enabled", () -> "false");
        registry.add("jwt.secret-key",
                () -> "ZWRpdG9yaWFsLWVkaXRvci10ZXN0LWtleS1ub3QtZm9yLXByb2R1Y3Rpb24=");
        registry.add("readyroad.admin.default-password", () -> "Editor-Test-Only-2026!");
    }

    @Autowired DataSource dataSource;
    @Autowired EditorialEditorService service;
    @Autowired EditorialArticleVersionService versionService;
    @Autowired EditorialArticleVersionDeletionService deletionService;
    @Autowired ObjectMapper objectMapper;

    private JdbcTemplate jdbc;

    @BeforeEach
    void resetEditorData() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("""
                TRUNCATE article_refresh_recommendations, article_performance_snapshots,
                         article_publications, article_image_localizations,
                         article_image_variants, article_image_assets, article_versions, articles
                RESTART IDENTITY
                """);
        jdbc.update("DELETE FROM article_briefs WHERE working_title = 'Focus keyword test'");
        jdbc.update("""
                DELETE FROM audit_logs
                WHERE event_type IN (
                    'EDITORIAL_ARTICLE_DRAFT_SAVED',
                    'EDITORIAL_ARTICLE_VERSION_DELETED'
                )
                """);
        jdbc.update("""
                UPDATE article_topics
                SET primary_language = title_language,
                    usp_id = (SELECT id FROM marketing_usp WHERE active ORDER BY priority, id LIMIT 1),
                    icp_id = (SELECT id FROM marketing_icp WHERE active ORDER BY id LIMIT 1),
                    content_pillar_id = (
                        SELECT id FROM marketing_content_pillars WHERE active ORDER BY priority, id LIMIT 1
                    ),
                    funnel_stage_id = (
                        SELECT id FROM marketing_funnel_stages WHERE stage_key = 'EDUCATION'
                    ),
                    conversion_goal_id = (
                        SELECT id FROM marketing_conversion_goals WHERE goal_key = 'CONTINUE_TOPIC_LEARNING'
                    ),
                    status = 'PLANNED'
                """);
    }

    @Test
    void blocksDirectDraftCreationWhenTheTopicHasNoApprovedStrategyContext() {
        jdbc.update("""
                UPDATE article_topics
                SET primary_language = NULL, usp_id = NULL, icp_id = NULL,
                    content_pillar_id = NULL, funnel_stage_id = NULL, conversion_goal_id = NULL
                WHERE id = 1
                """);

        assertThatThrownBy(() -> service.save(
                1, "AR", request("العنوان", "article-ar", "ملخص", "المحتوى", null), "admin"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("422 UNPROCESSABLE_ENTITY")
                .hasMessageContaining("BLOCKED_STRATEGY_CONTEXT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM articles", Integer.class)).isZero();
    }

    @Test
    void exposesTheExistingEditorialBacklogWithoutCreatingArticles() {
        var workspace = service.workspace();

        assertThat(workspace.languages()).containsExactly("AR", "NL", "FR", "EN");
        assertThat(workspace.topics()).hasSizeGreaterThanOrEqualTo(40);
        assertThat(workspace.topics().getFirst().topicKey()).isEqualTo("OFFICIAL-001");
        assertThat(workspace.topics().getFirst().articleId()).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM articles", Integer.class)).isZero();
    }

    @Test
    void createsAnArticleAndAnImmutableDraftVersionOnFirstSave() {
        var saved = service.save(1, "AR", request("العنوان", "article-ar", "ملخص", "المحتوى", null), "admin");

        assertThat(saved.created()).isTrue();
        assertThat(saved.articleCreated()).isTrue();
        assertThat(saved.lifecycleState()).isEqualTo("PLANNED");
        assertThat(saved.version().versionNumber()).isOne();
        assertThat(saved.version().language()).isEqualTo("AR");
        assertThat(saved.version().metaTitle()).isEqualTo("SEO العنوان");
        assertThat(saved.version().metaDescription()).isEqualTo("SEO ملخص");
        assertThat(saved.version().createdBy()).isEqualTo("admin");
        assertThat(service.versions(saved.articleId(), "AR")).hasSize(1);
        assertThat(auditCount(saved.articleId())).isOne();
    }

    @Test
    void prefersTheVersionMetadataFocusKeywordOverTheApprovedBrief() {
        var saved = service.save(
                1, "AR", request("العنوان", "article-ar", "ملخص", "المحتوى", null), "admin");
        insertApprovedBrief(1, "AR", "امتحان السياقة");
        var metadata = objectMapper.createObjectNode();
        metadata.put("focusKeyword", "العلامات المرورية");
        versionService.append(new EditorialArticleVersionDtos.AppendRequest(
                saved.articleId(), "AR", "العنوان", "article-ar", "ملخص", "المحتوى",
                metadata, objectMapper.createObjectNode(), "DRAFT"), "admin");

        assertThat(focusKeyword(1, "AR")).isEqualTo("العلامات المرورية");
    }

    @Test
    void fallsBackToTheFirstValidTargetQueryFromTheLatestApprovedSameLanguageBrief() {
        service.save(2, "NL", request("Titel", "artikel-nl", "Samenvatting", "Inhoud", null), "admin");
        insertApprovedBrief(2, "NL", "theorie-examen oefenen");

        assertThat(focusKeyword(2, "NL")).isEqualTo("theorie-examen oefenen");
    }

    @Test
    void rejectsParagraphQueriesAtTheDatabaseBoundary() {
        service.save(3, "FR", request("Titre", "article-fr", "Résumé", "Contenu", null), "admin");

        assertThatThrownBy(() -> insertApprovedBrief(3, "FR", "x".repeat(121)))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("chk_article_briefs_target_queries_valid");
        assertThat(focusKeyword(3, "FR")).isNull();
    }

    @Test
    void leavesTheFocusKeywordEmptyWithoutAnApprovedSameLanguageBrief() {
        service.save(4, "EN", request("Title", "article-en", "Summary", "Body", null), "admin");

        assertThat(focusKeyword(4, "EN")).isNull();
    }

    @Test
    void deletesOnlyAGuardedVersionAndPromotesThePreviousCurrentVersion() {
        var first = service.save(5, "EN", request("First", "first", "Summary", "First body", null), "admin");
        var second = service.save(5, "EN", request("Second", "second", "Summary", "Second body", 1), "admin");

        deletionService.delete(second.articleId(), second.version().id(), "admin");

        assertThat(service.versions(first.articleId(), "EN"))
                .extracting(EditorialEditorDtos.Version::id)
                .containsExactly(first.version().id());
        assertThat(service.versions(first.articleId(), "EN").getFirst().current()).isTrue();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM audit_logs
                WHERE event_type = 'EDITORIAL_ARTICLE_VERSION_DELETED'
                  AND entity_id = ?
                """, Integer.class, String.valueOf(second.version().id()))).isOne();
    }

    @Test
    void refusesDeletingTheLastVersionForALanguage() {
        var saved = service.save(6, "EN", request("Only", "only", "Summary", "Body", null), "admin");

        assertThatThrownBy(() -> deletionService.delete(saved.articleId(), saved.version().id(), "admin"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("last remaining version");
    }

    @Test
    void persistsValidatedInternalLinksInsideTheImmutableVersionMetadata() {
        var saved = service.save(1, "EN", new EditorialEditorDtos.SaveRequest(
                "Title",
                "linked-article",
                "Summary",
                "Body",
                "SEO Title",
                "SEO Summary",
                List.of(new EditorialInternalLinkDtos.Input("/exam", "Start the theory exam")),
                null), "admin");

        assertThat(saved.version().internalLinks()).containsExactly(
                new EditorialInternalLinkDtos.Link("EXAM", "/exam", "Start the theory exam"));
        assertThat(jdbc.queryForObject("""
                SELECT metadata -> 'internalLinks' -> 0 ->> 'targetPath'
                FROM article_versions WHERE id = ?
                """, String.class, saved.version().id())).isEqualTo("/exam");
    }

    @Test
    void persistsOnlyApprovedArticleTypographyTokensInsideVersionMetadata() {
        var typography = new EditorialEditorDtos.Typography(
                "LARGE", "DEFAULT", "COMPACT", "DEFAULT", "LARGE", "SECONDARY");
        var saved = service.save(1, "EN", new EditorialEditorDtos.SaveRequest(
                "Title",
                "styled-article",
                "Summary",
                "# Heading\n\nReadable body",
                "SEO Title",
                "SEO Summary",
                List.of(new EditorialInternalLinkDtos.Input("/exam", "Start the theory exam")),
                typography,
                null), "admin");

        assertThat(saved.version().typography()).isEqualTo(typography);
        assertThat(jdbc.queryForObject("""
                SELECT metadata -> 'typography' ->> 'textColor'
                FROM article_versions WHERE id = ?
                """, String.class, saved.version().id())).isEqualTo("SECONDARY");
        assertThat(service.versions(saved.articleId(), "EN").getFirst().typography())
                .isEqualTo(typography);

        var unsafe = new EditorialEditorDtos.Typography(
                "96PX", "DEFAULT", "DEFAULT", "DEFAULT", "DEFAULT", "DEFAULT");
        assertThatThrownBy(() -> service.save(2, "EN", new EditorialEditorDtos.SaveRequest(
                "Unsafe",
                "unsafe-style",
                "Summary",
                "Body",
                "SEO Unsafe",
                "SEO Unsafe summary",
                List.of(),
                unsafe,
                null), "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unsupported article typography value");
    }

    @Test
    void derivesTheContentGraphAndReportsOnlyDisconnectedArticleVersionsAsOrphans() {
        service.save(1, "EN", new EditorialEditorDtos.SaveRequest(
                "Connected",
                "connected",
                "Summary",
                "Body",
                "Connected | RijVia",
                "Connected description",
                List.of(new EditorialInternalLinkDtos.Input("/exam", "Start the theory exam")),
                null), "admin");
        service.save(2, "EN", request(
                "Disconnected", "disconnected", "Summary", "Body", null), "admin");

        var graph = service.workspace().contentGraph();

        assertThat(graph.articleNodeCount()).isEqualTo(2);
        assertThat(graph.assetNodeCount()).isOne();
        assertThat(graph.edgeCount()).isOne();
        assertThat(graph.orphanArticleCount()).isOne();
        assertThat(graph.orphanArticles())
                .extracting(EditorialContentGraphDtos.OrphanArticle::title)
                .containsExactly("Disconnected");
        assertThat(graph.edges().getFirst().targetPath()).isEqualTo("/exam");
    }

    @Test
    void treatsAnIdenticalRepeatedSaveAsIdempotent() {
        var request = request("Title", "article-en", "Summary", "Body", null);
        var first = service.save(1, "EN", request, "admin");
        var repeated = service.save(1, "EN", request, "admin");

        assertThat(first.created()).isTrue();
        assertThat(repeated.created()).isFalse();
        assertThat(repeated.version().id()).isEqualTo(first.version().id());
        assertThat(service.versions(first.articleId(), "EN")).hasSize(1);
        assertThat(auditCount(first.articleId())).isOne();
    }

    @Test
    void appendsChangedContentAndRejectsAStaleEditor() {
        var first = service.save(1, "EN", request("First", "first", "Summary", "First body", null), "admin");
        var second = service.save(1, "EN", request("Second", "second", "Summary", "Second body", 1), "admin");

        assertThat(second.version().versionNumber()).isEqualTo(2);
        assertThat(service.versions(first.articleId(), "EN"))
                .extracting(EditorialEditorDtos.Version::versionNumber)
                .containsExactly(2, 1);
        assertThatThrownBy(() -> service.save(
                1, "EN", request("Stale", "stale", "Summary", "Stale body", 1), "admin"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("409 CONFLICT");
        assertThat(service.versions(first.articleId(), "EN")).hasSize(2);
        assertThat(auditCount(first.articleId())).isEqualTo(2);
    }

    @Test
    void serializesConcurrentRepeatedSavesWithoutDuplicateVersions() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        var request = request("Concurrent", "concurrent", "Summary", "Body", null);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await();
                return service.save(2, "EN", request, "admin-a");
            });
            var second = executor.submit(() -> {
                start.await();
                return service.save(2, "EN", request, "admin-b");
            });
            start.countDown();

            assertThat(List.of(first.get().created(), second.get().created()))
                    .containsExactlyInAnyOrder(true, false);
        }

        long articleId = service.workspace().topics().stream()
                .filter(topic -> topic.topicId() == 2)
                .findFirst()
                .orElseThrow()
                .articleId();
        assertThat(service.versions(articleId, "EN")).hasSize(1);
        assertThat(auditCount(articleId)).isOne();
    }

    private EditorialEditorDtos.SaveRequest request(
            String title,
            String slug,
            String summary,
            String body,
            Integer expectedCurrentVersion) {
        return new EditorialEditorDtos.SaveRequest(
                title,
                slug,
                summary,
                body,
                "SEO " + title,
                "SEO " + summary,
                expectedCurrentVersion);
    }

    private int auditCount(long articleId) {
        return jdbc.queryForObject("""
                SELECT count(*) FROM audit_logs
                WHERE event_type = 'EDITORIAL_ARTICLE_DRAFT_SAVED'
                  AND entity_type = 'EDITORIAL_ARTICLE'
                  AND entity_id = ?
                """, Integer.class, String.valueOf(articleId));
    }

    private void insertApprovedBrief(long topicId, String language, String targetQuery) {
        jdbc.update("""
                INSERT INTO article_briefs (
                    article_topic_id, target_language, search_intent, working_title,
                    purpose, target_queries, primary_cta, legal_review_required, status
                ) VALUES (?, ?, 'INFORMATIONAL', 'Focus keyword test',
                          'Test purpose', jsonb_build_array(?), 'Continue', FALSE, 'APPROVED')
                """, topicId, language, targetQuery);
    }

    private String focusKeyword(long topicId, String language) {
        return service.workspace().topics().stream()
                .filter(topic -> topic.topicId() == topicId)
                .findFirst().orElseThrow()
                .currentVersions().stream()
                .filter(current -> current.language().equals(language))
                .findFirst().orElseThrow()
                .focusKeyword();
    }
}
