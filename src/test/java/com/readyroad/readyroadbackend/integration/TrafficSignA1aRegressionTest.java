package com.readyroad.readyroadbackend.integration;

import com.readyroad.readyroadbackend.domain.entity.RoadSign;
import com.readyroad.readyroadbackend.domain.entity.SignImportRun;
import com.readyroad.readyroadbackend.domain.entity.SignQuestion;
import com.readyroad.readyroadbackend.domain.enums.SignCategory;
import com.readyroad.readyroadbackend.domain.repository.RoadSignRepository;
import com.readyroad.readyroadbackend.domain.repository.SignQuestionRepository;
import com.readyroad.readyroadbackend.dto.response.TrafficSignResponse;
import com.readyroad.readyroadbackend.service.CanonicalRoadSignSyncService;
import com.readyroad.readyroadbackend.service.CanonicalSignCatalogService;
import com.readyroad.readyroadbackend.service.SignQuizImportService;
import com.readyroad.readyroadbackend.service.TrafficSignService;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Pattern;
import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import org.springframework.test.context.ContextConfiguration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regression guard for Traffic Sign A1a data integrity.
 *
 * <p>
 * Ensures that A1a canonical data is correctly stored, retrieved, and
 * rendered through the full service to mapper to DTO pipeline, with no
 * escaped unicode sequences (backslash-uXXXX) in any multilingual field.
 * </p>
 *
 * <p>
 * Seeds its own A1a data into the test database to mirror what V86 does in production.
 * </p>
 */
@SpringBootTest
@ActiveProfiles("test")
@ContextConfiguration(initializers = PostgresTestDatabase.class)
@Transactional
@DisplayName("Feature: Traffic Sign A1a Data Integrity Regression Guard")
class TrafficSignA1aRegressionTest {

    // ── Canonical V6 / V86 values ──────────────────────
    private static final String SIGN_CODE = "A1a";
    private static final String CATEGORY_CODE = "A";
    // Values come from signs_import/A1a/sign.json.
    private static final String NAME_EN = "Dangerous bend to the left";
    private static final String NAME_AR = "منعطف خطير إلى اليسار";
    private static final String NAME_NL = "Gevaarlijke bocht naar links";
    private static final String NAME_FR = "Virage dangereux à gauche";
    private static final String DESC_EN = "Warns of a dangerous bend to the left where loss of control or reduced visibility may occur, especially at higher speeds.";
    private static final String DESC_AR = "تحذير من منعطف خطير إلى اليسار حيث قد يحدث فقدان للسيطرة أو تتراجع الرؤية، خصوصاً عند السرعات العالية.";
    private static final String DESC_NL = "Waarschuwt voor een gevaarlijke bocht naar links waar de weg scherp van richting verandert en verlies van controle of beperkt zicht kan optreden, vooral bij hogere snelheid.";
    private static final String DESC_FR = "Avertit d'un virage dangereux à gauche où une perte de contrôle ou une visibilité réduite peut se produire, surtout à vitesse élevée.";

    /**
     * Detects literal escaped unicode sequences like \\u0639 or \\u00E9 in
     * strings.
     */
    private static final Pattern ESCAPED_UNICODE = Pattern.compile("\\\\u[0-9A-Fa-f]{4}");

    @Autowired
    private TrafficSignService trafficSignService;

    @Autowired
    private RoadSignRepository RoadSignRepository;

    @Autowired
    private SignQuestionRepository signQuestionRepository;

    @Autowired
    private SignQuizImportService signQuizImportService;

    @Autowired
    private CanonicalSignCatalogService canonicalSignCatalogService;

    @Autowired
    private CanonicalRoadSignSyncService canonicalRoadSignSyncService;

    private RoadSign a1a;

    @BeforeEach
    void seedA1a() {
        // If A1a already exists (from another test), delete it to start fresh
        RoadSignRepository.findBySignCode(SIGN_CODE)
                .ifPresent(RoadSignRepository::delete);
        RoadSignRepository.flush();

        // Insert A1a with canonical V86 data
        a1a = new RoadSign();
        a1a.setSignCode(SIGN_CODE);
        a1a.setNormalizedSignCode(SIGN_CODE.toLowerCase());
        a1a.setCategory(SignCategory.DANGER);
        a1a.setNameEn(NAME_EN);
        a1a.setNameAr(NAME_AR);
        a1a.setNameNl(NAME_NL);
        a1a.setNameFr(NAME_FR);
        a1a.setDescriptionEn(DESC_EN);
        a1a.setDescriptionAr(DESC_AR);
        a1a.setDescriptionNl(DESC_NL);
        a1a.setDescriptionFr(DESC_FR);
        a1a.setImagePath("/images/signs/danger_signs/A1a Gevaarlijke bocht naar links.png");
        a1a.setIsActive(true);
        canonicalSignCatalogService.applyCanonicalFields(
                a1a,
                canonicalSignCatalogService.findSeedByRouteCode(SIGN_CODE).orElseThrow());
        a1a = RoadSignRepository.saveAndFlush(a1a);
    }

    // ── Scenario: API response correctness for A1a ─────

    @Nested
    @DisplayName("Scenario: Contract verification — API response correctness for A1a")
    class ContractVerification {

        @Test
        @DisplayName("Given A1a exists, When getSignByCode is called, Then response contains canonical names")
        void a1a_returns_canonical_names() {
            TrafficSignResponse response = trafficSignService.getSignByCode(SIGN_CODE);

            assertThat(response.signCode()).isEqualTo(SIGN_CODE);
            assertThat(response.nameEn()).isEqualTo(NAME_EN);
            assertThat(response.nameAr()).isEqualTo(NAME_AR);
            assertThat(response.nameNl()).isEqualTo(NAME_NL);
            assertThat(response.nameFr()).isEqualTo(NAME_FR);
        }

        @Test
        @DisplayName("Given A1a exists, When getSignByCode is called, Then all 4 descriptions are non-empty")
        void a1a_has_non_empty_descriptions() {
            TrafficSignResponse response = trafficSignService.getSignByCode(SIGN_CODE);

            assertThat(response.descriptionEn()).isNotBlank().isEqualTo(DESC_EN);
            assertThat(response.descriptionAr()).isNotBlank().isEqualTo(DESC_AR);
            assertThat(response.descriptionNl()).isNotBlank().isEqualTo(DESC_NL);
            assertThat(response.descriptionFr()).isNotBlank().isEqualTo(DESC_FR);
        }

        @Test
        @DisplayName("Given A1a exists, When getSignByCode is called, Then category is A (Warning/Danger)")
        void a1a_has_correct_category() {
            TrafficSignResponse response = trafficSignService.getSignByCode(SIGN_CODE);

            assertThat(response.categoryCode()).isEqualTo(CATEGORY_CODE);
        }

        @Test
        @DisplayName("Given A1a isActive=true, Then it appears in getAllActiveSigns")
        void a1a_is_active_and_delivered() {
            List<TrafficSignResponse> allActive = trafficSignService.getAllActiveSigns();
            assertThat(allActive)
                    .extracting(TrafficSignResponse::signCode)
                    .contains(SIGN_CODE);
        }
    }

    // ── Scenario: No escaped unicode in multilingual fields ─

    @Nested
    @DisplayName("Scenario: Regression guard — no escaped unicode in response fields")
    class UnicodeRegressionGuard {

        @Test
        @DisplayName("Given A1a response, Then no field contains escaped backslash-u sequences")
        void a1a_response_has_no_escaped_unicode() {
            TrafficSignResponse response = trafficSignService.getSignByCode(SIGN_CODE);

            // Check every multilingual field for escaped unicode sequences
            assertNoEscapedUnicode("nameEn", response.nameEn());
            assertNoEscapedUnicode("nameAr", response.nameAr());
            assertNoEscapedUnicode("nameNl", response.nameNl());
            assertNoEscapedUnicode("nameFr", response.nameFr());
            assertNoEscapedUnicode("descriptionEn", response.descriptionEn());
            assertNoEscapedUnicode("descriptionAr", response.descriptionAr());
            assertNoEscapedUnicode("descriptionNl", response.descriptionNl());
            assertNoEscapedUnicode("descriptionFr", response.descriptionFr());
            assertNoEscapedUnicode("categoryCode", response.categoryCode());
        }

        @Test
        @DisplayName("Given A1a response, Then all multilingual fields are valid UTF-8 strings")
        void a1a_response_fields_are_valid_utf8() {
            TrafficSignResponse response = trafficSignService.getSignByCode(SIGN_CODE);

            // Arabic fields must contain Arabic characters (U+0600..U+06FF range)
            assertThat(response.nameAr())
                    .as("nameAr must contain Arabic script characters")
                    .matches(".*[\u0600-\u06FF].*");
            assertThat(response.descriptionAr())
                    .as("descriptionAr must contain Arabic script characters")
                    .matches(".*[\u0600-\u06FF].*");

            // French fields with accented characters must contain actual accented chars
            assertThat(response.nameFr()).contains("à");
            assertThat(response.descriptionFr()).contains("à");
        }

        @Test
        @DisplayName("Given all active signs, Then no sign has escaped unicode in any field")
        void no_active_sign_has_escaped_unicode() {
            List<TrafficSignResponse> allSigns = trafficSignService.getAllActiveSigns();
            assertThat(allSigns).isNotEmpty();

            for (TrafficSignResponse sign : allSigns) {
                String prefix = "sign[" + sign.signCode() + "].";
                assertNoEscapedUnicode(prefix + "nameEn", sign.nameEn());
                assertNoEscapedUnicode(prefix + "nameAr", sign.nameAr());
                assertNoEscapedUnicode(prefix + "nameNl", sign.nameNl());
                assertNoEscapedUnicode(prefix + "nameFr", sign.nameFr());
                if (sign.descriptionEn() != null)
                    assertNoEscapedUnicode(prefix + "descriptionEn", sign.descriptionEn());
                if (sign.descriptionAr() != null)
                    assertNoEscapedUnicode(prefix + "descriptionAr", sign.descriptionAr());
                if (sign.descriptionNl() != null)
                    assertNoEscapedUnicode(prefix + "descriptionNl", sign.descriptionNl());
                if (sign.descriptionFr() != null)
                    assertNoEscapedUnicode(prefix + "descriptionFr", sign.descriptionFr());
            }
        }
    }

    @Nested
    @DisplayName("Scenario: canonical synchronization repairs database pollution")
    class SignsImportTranslationGuard {

        @Test
        @DisplayName("Given A1b has stale text, Then synchronization repairs the derived row before API read")
        void a1b_database_pollution_is_repaired_before_api_read() {
            RoadSignRepository.findBySignCode("A1b")
                    .ifPresent(RoadSignRepository::delete);
            RoadSignRepository.flush(); // Hibernate would otherwise insert before deleting

            RoadSign pollutedA1b = new RoadSign();
            pollutedA1b.setSignCode("A1b");
            pollutedA1b.setNormalizedSignCode("a1b");
            pollutedA1b.setCategory(SignCategory.DANGER);
            pollutedA1b.setNameEn("Dangerous bend to the right");
            pollutedA1b.setNameNl("Gevaarlijke bocht naar rechts");
            pollutedA1b.setNameFr("Dangerous bend to the right");
            pollutedA1b.setNameAr("Dangerous bend to the right");
            pollutedA1b.setDescriptionEn(
                    "Warns of a dangerous bend to the right where vehicles may lose control or drift toward the centre of the road, especially at higher speeds.");
            pollutedA1b.setDescriptionNl(
                    "Waarschuwt voor een gevaarlijke bocht naar rechts waar voertuigen de controle kunnen verliezen of naar het midden van de rijbaan kunnen driften, vooral bij hogere snelheid.");
            pollutedA1b.setDescriptionFr("");
            pollutedA1b.setDescriptionAr("");
            pollutedA1b.setImagePath("/images/signs/danger_signs/A1b Gevaarlijke bocht naar rechts.png");
            pollutedA1b.setIsActive(true);
            RoadSignRepository.saveAndFlush(pollutedA1b);

            canonicalRoadSignSyncService.syncCanonicalFields();
            TrafficSignResponse response = trafficSignService.getSignByCode("A1b");

            assertThat(response.nameFr()).isEqualTo("Virage dangereux à droite");
            assertThat(response.nameAr()).isEqualTo("منعطف خطير إلى اليمين");
            assertThat(response.descriptionFr())
                    .contains("virage dangereux à droite")
                    .doesNotContain("�")
                    .isNotEqualTo(response.descriptionEn());
            assertThat(response.descriptionAr())
                    .contains("منعطف خطير إلى اليمين")
                    .doesNotContain("????")
                    .isNotEqualTo(response.descriptionEn());
        }
    }

    // ── Scenario: A1a is not confused with siblings ────

    @Nested
    @DisplayName("Scenario: A1a is distinct from A1b (no content swap)")
    class ContentSwapGuard {

        @Test
        @DisplayName("Given A1a, Then names do NOT contain 'right' or 'droite' or 'rechts' or 'لليمين'")
        void a1a_does_not_contain_right_direction_content() {
            TrafficSignResponse response = trafficSignService.getSignByCode(SIGN_CODE);

            // A1a = left bend. Must NOT contain right-direction text (that's A1b).
            assertThat(response.nameEn().toLowerCase()).doesNotContain("right");
            assertThat(response.nameFr().toLowerCase()).doesNotContain("droite");
            assertThat(response.nameNl().toLowerCase()).doesNotContain("rechts");
            assertThat(response.nameAr()).doesNotContain("لليمين");

            // Must contain left-direction text
            assertThat(response.nameEn().toLowerCase()).contains("left");
            assertThat(response.nameFr().toLowerCase()).contains("gauche");
            assertThat(response.nameNl().toLowerCase()).contains("links");
            assertThat(response.nameAr()).contains("اليسار"); // matches لليسار and إلى اليسار
        }

        @Test
        @DisplayName("Given A1a, Then names are NOT 'Speed bump' / 'مطب' (the previous wrong content)")
        void a1a_is_not_the_old_wrong_content() {
            TrafficSignResponse response = trafficSignService.getSignByCode(SIGN_CODE);

            assertThat(response.nameEn()).isNotEqualToIgnoringCase("Speed bump");
            assertThat(response.nameAr()).isNotEqualTo("مطب");
            assertThat(response.nameNl()).isNotEqualToIgnoringCase("Verkeersdrempel");
            assertThat(response.nameFr()).isNotEqualToIgnoringCase("Ralentisseur");
        }
    }

    // ── Scenario: Sign quiz import remains idempotent ───

    @Nested
    @DisplayName("Scenario: Sign quiz import idempotency")
    class SignQuizImportGuard {

        @Test
        @DisplayName("Given canonical data already exists, When import runs again, Then no rows change and real drift remains detectable")
        void sign_quiz_import_is_idempotent() {
            SignImportRun firstRun = signQuizImportService.runImport("TEST_IDEMPOTENT_INITIAL");
            SignImportRun secondRun = signQuizImportService.runImport("TEST_IDEMPOTENT_REPEAT");

            assertThat(firstRun.getStatus()).isEqualTo("SUCCESS");
            assertThat(secondRun.getStatus()).isEqualTo("SUCCESS");
            assertThat(secondRun.getSignsCreated()).isZero();
            assertThat(secondRun.getSignsUpdated()).isZero();
            assertThat(secondRun.getQuestionsCreated()).isZero();
            assertThat(secondRun.getQuestionsUpdated()).isZero();
            assertThat(secondRun.getExamsCreated()).isZero();
            assertThat(secondRun.getErrorsCount()).isZero();

            RoadSign driftedSign = RoadSignRepository.findBySignCode(SIGN_CODE).orElseThrow();
            driftedSign.setNameEn("DRIFTED SIGN NAME");
            RoadSignRepository.saveAndFlush(driftedSign);

            SignQuestion driftedQuestion = signQuestionRepository.findByQuestionRef("A1a_Q01").orElseThrow();
            driftedQuestion.setQuestionEn("DRIFTED QUESTION TEXT");
            signQuestionRepository.saveAndFlush(driftedQuestion);

            SignImportRun repairRun = signQuizImportService.runImport("TEST_IDEMPOTENT_DRIFT_REPAIR");

            assertThat(repairRun.getStatus()).isEqualTo("SUCCESS");
            assertThat(repairRun.getSignsCreated()).isZero();
            assertThat(repairRun.getSignsUpdated()).isEqualTo(1);
            assertThat(repairRun.getQuestionsCreated()).isZero();
            assertThat(repairRun.getQuestionsUpdated()).isEqualTo(1);
            assertThat(repairRun.getErrorsCount()).isZero();
            assertThat(RoadSignRepository.findBySignCode(SIGN_CODE).orElseThrow().getNameEn()).isEqualTo(NAME_EN);
            assertThat(signQuestionRepository.findByQuestionRef("A1a_Q01").orElseThrow().getQuestionEn())
                    .isNotEqualTo("DRIFTED QUESTION TEXT");
        }
    }

    // ── Helper ─────────────────────────────────────────

    private void assertNoEscapedUnicode(String fieldName, String value) {
        if (value == null)
            return;
        assertThat(ESCAPED_UNICODE.matcher(value).find())
                .as("Field '%s' must not contain escaped unicode sequences, but was: %s", fieldName, value)
                .isFalse();
    }
}
