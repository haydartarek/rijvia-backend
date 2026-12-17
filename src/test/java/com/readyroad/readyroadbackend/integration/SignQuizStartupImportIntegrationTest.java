package com.readyroad.readyroadbackend.integration;

import com.readyroad.readyroadbackend.ReadyroadApplication;
import com.readyroad.readyroadbackend.domain.entity.SignImportRun;
import com.readyroad.readyroadbackend.domain.entity.RoadSign;
import com.readyroad.readyroadbackend.service.CanonicalRoadSignSyncService;
import com.readyroad.readyroadbackend.service.CanonicalSignCatalogService;
import com.readyroad.readyroadbackend.service.SignQuizDataInitializer;
import org.springframework.jdbc.core.JdbcTemplate;
import com.readyroad.readyroadbackend.domain.repository.RoadSignRepository;
import com.readyroad.readyroadbackend.domain.repository.SignImportRunRepository;
import com.readyroad.readyroadbackend.domain.repository.SignQuestionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.util.ArrayList;
import java.util.List;
import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("Feature: Sign quiz startup import regression guard")
class SignQuizStartupImportIntegrationTest {

    @Test
    @DisplayName("Clean startup imports sign quiz data using the default module-relative dataset path")
    void startupImportUsesDefaultModuleRelativePath() {
        assertStartupImportSucceeds(null);
    }

    @Test
    @DisplayName("Clean startup imports sign quiz data even when the configured path is invalid")
    void startupImportFallsBackWhenConfiguredPathIsInvalid() {
        assertStartupImportSucceeds("missing/signs_import");
    }

    @Test
    @DisplayName("Canonical reconciliation and an empty sign question bank preserve road-sign identities")
    void reconcileWithoutDeletingExistingRoadSigns() {
        try (ConfigurableApplicationContext context = startApplication(null)) {
            JdbcTemplate jdbc = context.getBean(JdbcTemplate.class);
            RoadSignRepository signs = context.getBean(RoadSignRepository.class);
            CanonicalSignCatalogService catalog = context.getBean(CanonicalSignCatalogService.class);
            CanonicalRoadSignSyncService sync = context.getBean(CanonicalRoadSignSyncService.class);
            SignQuizDataInitializer initializer = context.getBean(SignQuizDataInitializer.class);

            // Guard every destructive fixture operation: never use the application DB.
            assertThat(jdbc.queryForObject("SELECT current_database()", String.class))
                    .matches("rijvia_test_[0-9a-f]{32}");
            List<Long> canonicalIds = jdbc.queryForList(
                    "SELECT id FROM road_signs WHERE is_active ORDER BY id", Long.class);
            assertThat(canonicalIds).hasSize(catalog.getCanonicalSeeds().size());

            RoadSign legacy = new RoadSign();
            catalog.applyCanonicalFields(legacy, catalog.getCanonicalSeeds().iterator().next());
            legacy.setSignCode("ZZ99");
            legacy.setNormalizedSignCode("zz99");
            legacy.setImagePath("test/legacy-zz99.png");
            legacy.setIsActive(true);
            Long legacyId = signs.saveAndFlush(legacy).getId();

            sync.syncCanonicalFields();
            assertThat(signs.findById(legacyId)).isPresent();
            assertThat(signs.findById(legacyId).orElseThrow().getIsActive()).isFalse();
            assertThat(jdbc.queryForList(
                    "SELECT id FROM road_signs WHERE is_active ORDER BY id", Long.class))
                    .containsExactlyElementsOf(canonicalIds);
            assertThat(sync.syncCanonicalFields()).isZero();

            // Reproduce the previously destructive startup branch in this disposable database.
            jdbc.execute("TRUNCATE TABLE sign_questions CASCADE");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sign_questions", Long.class)).isZero();
            initializer.onApplicationReady();
            assertThat(jdbc.queryForList(
                    "SELECT id FROM road_signs WHERE is_active ORDER BY id", Long.class))
                    .containsExactlyElementsOf(canonicalIds);
            assertThat(signs.findById(legacyId)).isPresent();
            assertThat(signs.findById(legacyId).orElseThrow().getIsActive()).isFalse();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sign_questions", Long.class))
                    .isEqualTo(8L * canonicalIds.size());
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sign_exams", Long.class))
                    .isEqualTo((long) canonicalIds.size());
            SignImportRun lastRun = context.getBean(SignImportRunRepository.class)
                    .findTopByOrderByCreatedAtDesc().orElseThrow();
            assertThat(lastRun.getStatus()).isEqualTo("SUCCESS");
            assertThat(lastRun.getErrorsCount()).isZero();

            List<Long> questionIds = jdbc.queryForList(
                    "SELECT id FROM sign_questions ORDER BY id", Long.class);
            List<Long> examIds = jdbc.queryForList("SELECT id FROM sign_exams ORDER BY id", Long.class);
            initializer.onApplicationReady();
            assertThat(jdbc.queryForList("SELECT id FROM sign_questions ORDER BY id", Long.class))
                    .containsExactlyElementsOf(questionIds);
            assertThat(jdbc.queryForList("SELECT id FROM sign_exams ORDER BY id", Long.class))
                    .containsExactlyElementsOf(examIds);
            assertThat(jdbc.queryForList(
                    "SELECT id FROM road_signs WHERE is_active ORDER BY id", Long.class))
                    .containsExactlyElementsOf(canonicalIds);
            assertThat(signs.findById(legacyId)).isPresent();
            SignImportRun repeatedRun = context.getBean(SignImportRunRepository.class)
                    .findTopByOrderByCreatedAtDesc().orElseThrow();
            assertThat(repeatedRun.getStatus()).isEqualTo("SUCCESS");
            assertThat(repeatedRun.getErrorsCount()).isZero();
        }
    }

    private void assertStartupImportSucceeds(String configuredImportPath) {
        try (ConfigurableApplicationContext context = startApplication(configuredImportPath)) {
            RoadSignRepository roadSignRepository = context.getBean(RoadSignRepository.class);
            SignQuestionRepository signQuestionRepository = context.getBean(SignQuestionRepository.class);
            SignImportRunRepository signImportRunRepository = context.getBean(SignImportRunRepository.class);

            assertThat(roadSignRepository.countByIsActiveTrue()).isGreaterThan(0);
            assertThat(signQuestionRepository.count()).isGreaterThan(0);
            assertThat(roadSignRepository.findFirstBySignCodeAndIsActiveTrueOrderByIdAsc("A1a")).isPresent();

            SignImportRun lastRun = signImportRunRepository.findTopByOrderByCreatedAtDesc()
                    .orElseThrow(() -> new AssertionError("Expected a startup sign import run"));

            assertThat(lastRun.getStatus()).isEqualTo("SUCCESS");
            assertThat(lastRun.getErrorsCount()).isZero();
            assertThat(lastRun.getSignsProcessed()).isGreaterThan(0);
            assertThat(lastRun.getQuestionsCreated() + lastRun.getQuestionsUpdated()).isGreaterThan(0);
        }
    }

    private ConfigurableApplicationContext startApplication(String configuredImportPath) {
        List<String> arguments = new ArrayList<>(List.of(
                "--spring.security.mode=dev",
                "--jwt.secret-key=cmVhZHlyb2FkLXRlc3Qtb25seS1qd3Qtc2VjcmV0LW5vdC1mb3ItcHJvZHVjdGlvbi0yMDI2",
                "--jwt.expiration=3600000",
                "--jwt.refresh-token.expiration=604800000",
                "--jwt.issuer=readyroad-test",
                "--jwt.header=Authorization",
                "--jwt.prefix=Bearer",
                "--readyroad.admin.default-password=test-admin-password",
                "--spring.jmx.enabled=false",
                "--server.port=0"));

        if (configuredImportPath != null) {
            arguments.add("--readyroad.signs-import.path=" + configuredImportPath);
        }

        return new SpringApplicationBuilder(ReadyroadApplication.class)
                .web(WebApplicationType.NONE)
                .initializers(new PostgresTestDatabase())
                .run(arguments.toArray(String[]::new));
    }
}
