package com.readyroad.readyroadbackend.integration.phase6;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.readyroad.readyroadbackend.domain.entity.Category;
import com.readyroad.readyroadbackend.domain.entity.QuizAnswerOption;
import com.readyroad.readyroadbackend.domain.entity.QuizQuestion;
import com.readyroad.readyroadbackend.domain.entity.RoadSign;
import com.readyroad.readyroadbackend.domain.entity.User;
import com.readyroad.readyroadbackend.domain.enums.CategoryContentScope;
import com.readyroad.readyroadbackend.domain.enums.SignCategory;
import com.readyroad.readyroadbackend.domain.repository.CategoryRepository;
import com.readyroad.readyroadbackend.domain.repository.QuizQuestionRepository;
import com.readyroad.readyroadbackend.domain.repository.RoadSignRepository;
import com.readyroad.readyroadbackend.domain.repository.UserRepository;
import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import com.readyroad.readyroadbackend.testsupport.TestUsers;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 6: learner progress stays correct over repeated practice, through the real HTTP API.
 *
 * <p>Answers are posted to {@code POST /api/quiz/questions/{id}/answer} and read back from
 * {@code GET /api/users/me/progress/overall}. The JSON is checked by field name only, and the
 * numbers are compared with sums read straight from the PostgreSQL tables.
 *
 * <p>Accounting policy under test (current code): every accepted submission counts as one attempt
 * in {@code user_category_progress}, while {@code user_question_history} keeps one row per learner
 * and question. The test class is transactional (rolled back), because no commit boundary is
 * under test here.
 */
@SpringBootTest
@ActiveProfiles("test")
@ContextConfiguration(initializers = PostgresTestDatabase.class)
@TestPropertySource(properties = "spring.security.mode=dev")
@Transactional
@DisplayName("Phase 6: Data Integrity Over Time (API-Based)")
public class Phase6DataIntegrityOverTimeBDDTest {

        private static final int QUESTION_COUNT = 12;

        @Autowired
        private WebApplicationContext context;
        @Autowired
        private ObjectMapper objectMapper;
        @Autowired
        private JdbcTemplate jdbcTemplate;
        @Autowired
        private EntityManager entityManager;
        @Autowired
        private UserRepository userRepository;
        @Autowired
        private CategoryRepository categoryRepository;
        @Autowired
        private RoadSignRepository roadSignRepository;
        @Autowired
        private QuizQuestionRepository quizQuestionRepository;

        private MockMvc mockMvc;
        private Long learnerId;
        private Long otherLearnerId;
        private RequestPostProcessor learner;
        private RequestPostProcessor otherLearner;
        private Category category;
        private final List<QuizQuestion> questions = new ArrayList<>();

        @BeforeEach
        void setUp() {
                mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

                learnerId = TestUsers.create(userRepository);
                otherLearnerId = TestUsers.create(userRepository);
                learner = authenticateAs(learnerId);
                otherLearner = authenticateAs(otherLearnerId);

                String suffix = String.valueOf(System.nanoTime() % 10_000_000L);
                category = new Category();
                category.setCode("P" + suffix);
                category.setNameEn("Integrity Test Category");
                category.setNameAr("فئة اختبار السلامة");
                category.setNameNl("Integriteit testcategorie");
                category.setNameFr("Catégorie de test d'intégrité");
                // Overall progress only counts categories that support the theory exam.
                category.setContentScope(CategoryContentScope.THEORETICAL_EXAM);
                category.setIsActive(true);
                category = categoryRepository.save(category);

                RoadSign sign = new RoadSign();
                sign.setSignCode("P" + suffix);
                sign.setNormalizedSignCode("P" + suffix);
                sign.setNameEn("Integrity Test Sign");
                sign.setNameAr("علامة اختبار السلامة");
                sign.setNameNl("Integriteit testteken");
                sign.setNameFr("Signe de test d'intégrité");
                sign.setCategory(SignCategory.DANGER);
                sign.setImagePath("/images/signs/test.png");
                sign.setIsActive(true);
                sign = roadSignRepository.save(sign);

                for (int i = 1; i <= QUESTION_COUNT; i++) {
                        QuizQuestion question = new QuizQuestion();
                        question.setQuestionEn("Integrity test question " + i);
                        question.setQuestionAr("سؤال اختبار السلامة " + i);
                        question.setQuestionNl("Integriteit testvraag " + i);
                        question.setQuestionFr("Question de test d'intégrité " + i);
                        question.setDifficultyLevel(QuizQuestion.DifficultyLevel.MEDIUM);
                        question.setQuestionType(QuizQuestion.QuestionType.MULTIPLE_CHOICE);
                        question.setCategory(category);
                        question.setRoadSign(sign);
                        question.setStatus(QuizQuestion.QuestionStatus.PUBLISHED);
                        question.setPublishedAt(LocalDateTime.now().minusDays(1));
                        question.setIsActive(true);
                        question.getOptions().add(option(question, "Correct", true, 1));
                        question.getOptions().add(option(question, "Wrong", false, 2));
                        questions.add(quizQuestionRepository.saveAndFlush(question));
                }
        }

        @Test
        @DisplayName("Scenario: Valid practice submission updates learner progress")
        void testPracticeSubmissionsUpdateProgressConsistentlyViaAPI() throws Exception {
                // Given: an authenticated learner with no progress
                assertThat(overall(learner).path("totalAttempted").asInt()).isZero();

                // When: the learner submits 10 answers, 7 correct and 3 wrong, through the practice API
                for (int index = 0; index < 10; index++) {
                        QuizQuestion question = questions.get(index);
                        boolean correct = index < 7;
                        JsonNode feedback = answer(learner, question, correct ? correctOption(question) : wrongOption(question), 5);
                        assertThat(feedback.path("isCorrect").asBoolean()).isEqualTo(correct);
                }

                // Then: the overall progress reports exactly those submissions
                JsonNode progress = overall(learner);
                assertThat(progress.path("totalAttempted").asInt()).isEqualTo(10);
                assertThat(progress.path("totalCorrect").asInt()).isEqualTo(7);
                assertThat(progress.path("overallAccuracy").asDouble()).isCloseTo(70.0, within(0.01));
                assertThat(progress.path("questionsRemaining").asInt()).isEqualTo(500 - 10);

                // And: the persisted rows agree with the JSON, read independently from the tables
                assertThat(progressRows(learnerId)).containsExactly(10_000 + 7);
                assertThat(historyRows(learnerId)).isEqualTo(10);
        }

        @Test
        @DisplayName("Scenario: Repeated submissions respect progress accounting rules")
        void repeatedSubmissionsCountAsAttemptsWithoutDuplicatingRows() throws Exception {
                // Given: a learner who already answered one question correctly
                QuizQuestion question = questions.get(0);
                answer(learner, question, correctOption(question), 5);
                assertThat(progressRows(learnerId)).containsExactly(1_000 + 1);

                // When: the same question is answered again, wrongly
                answer(learner, question, wrongOption(question), 5);

                // Then: it counts as a second attempt in the one progress row, and history keeps one row
                assertThat(progressRows(learnerId)).containsExactly(2_000 + 1);
                assertThat(historyRows(learnerId)).isEqualTo(1);
                JsonNode progress = overall(learner);
                assertThat(progress.path("totalAttempted").asInt()).isEqualTo(2);
                assertThat(progress.path("totalCorrect").asInt()).isEqualTo(1);
                assertThat(progress.path("overallAccuracy").asDouble()).isCloseTo(50.0, within(0.01));
        }

        @Test
        @DisplayName("Scenario: Progress API exposes consistent JSON")
        void testProgressVerificationUsesJSONOnly() throws Exception {
                // Given: committed learner progress
                for (int index = 0; index < 4; index++) {
                        QuizQuestion question = questions.get(index);
                        answer(learner, question, index < 3 ? correctOption(question) : wrongOption(question), 5);
                }

                // When: the authenticated learner requests progress
                MvcResult result = mockMvc.perform(get("/api/users/me/progress/overall").with(learner))
                                .andExpect(status().isOk())
                                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                                .andReturn();
                JsonNode json = objectMapper.readTree(result.getResponse().getContentAsString());

                // Then: the response has the current contract, without any DTO class involved
                for (String number : List.of("totalAttempted", "totalCorrect", "overallAccuracy", "questionsRemaining",
                                "studyStreak", "totalExamsTaken", "lessonsStartedCount")) {
                        assertThat(json.path(number).isNumber()).as(number).isTrue();
                }
                for (String array : List.of("weakCategories", "strongCategories", "mostStudiedCategories")) {
                        assertThat(json.path(array).isArray()).as(array).isTrue();
                }
                assertThat(json.path("recommendedDifficulty").asText()).isIn("EASY", "MEDIUM", "HARD");

                // And: the values match independently verified database data
                entityManager.flush();
                Integer attempted = jdbcTemplate.queryForObject(
                                "SELECT COALESCE(SUM(questions_attempted), 0) FROM user_category_progress WHERE user_id = ?",
                                Integer.class, learnerId);
                Integer correct = jdbcTemplate.queryForObject(
                                "SELECT COALESCE(SUM(correct_answers), 0) FROM user_category_progress WHERE user_id = ?",
                                Integer.class, learnerId);
                assertThat(json.path("totalAttempted").asInt()).isEqualTo(attempted).isEqualTo(4);
                assertThat(json.path("totalCorrect").asInt()).isEqualTo(correct).isEqualTo(3);
        }

        @Test
        @DisplayName("Scenario: Rejected submission does not corrupt progress")
        void rejectedSubmissionsLeaveProgressUnchanged() throws Exception {
                // Given: existing learner progress
                QuizQuestion first = questions.get(0);
                QuizQuestion second = questions.get(1);
                answer(learner, first, correctOption(first), 5);
                int[] before = progressRows(learnerId);

                // When: an option of another question is submitted
                mockMvc.perform(post("/api/quiz/questions/" + first.getId() + "/answer").with(learner)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(correctOption(second), 5)))
                                .andExpect(status().isBadRequest());
                // And: a question that does not exist is answered
                mockMvc.perform(post("/api/quiz/questions/999999999/answer").with(learner)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(correctOption(first), 5)))
                                .andExpect(status().isNotFound());
                // And: an invalid time is sent
                mockMvc.perform(post("/api/quiz/questions/" + first.getId() + "/answer").with(learner)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(correctOption(first), 0)))
                                .andExpect(status().isBadRequest());
                // And: the request is anonymous
                mockMvc.perform(post("/api/quiz/questions/" + first.getId() + "/answer")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(correctOption(first), 5)))
                                .andExpect(status().isUnauthorized());

                // Then: nothing changed
                assertThat(progressRows(learnerId)).isEqualTo(before);
                assertThat(historyRows(learnerId)).isEqualTo(1);
                assertThat(overall(learner).path("totalAttempted").asInt()).isEqualTo(1);
        }

        @Test
        @DisplayName("Scenario: User progress remains isolated")
        void oneLearnersSubmissionsDoNotTouchAnotherLearner() throws Exception {
                // Given: two independent learners
                // When: one of them submits practice answers
                for (int index = 0; index < 3; index++) {
                        QuizQuestion question = questions.get(index);
                        answer(learner, question, correctOption(question), 5);
                }

                // Then: only that learner's progress is affected
                assertThat(overall(learner).path("totalAttempted").asInt()).isEqualTo(3);
                JsonNode other = overall(otherLearner);
                assertThat(other.path("totalAttempted").asInt()).isZero();
                assertThat(other.path("totalCorrect").asInt()).isZero();
                assertThat(progressRows(otherLearnerId)).isEmpty();
                assertThat(historyRows(otherLearnerId)).isZero();
        }

        // ---------------------------------------------------------------- helpers

        private RequestPostProcessor authenticateAs(Long userId) {
                User user = userRepository.findById(userId).orElseThrow();
                return authentication(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));
        }

        private JsonNode overall(RequestPostProcessor as) throws Exception {
                MvcResult result = mockMvc.perform(get("/api/users/me/progress/overall").with(as))
                                .andExpect(status().isOk()).andReturn();
                return objectMapper.readTree(result.getResponse().getContentAsString());
        }

        private JsonNode answer(RequestPostProcessor as, QuizQuestion question, QuizAnswerOption option, int seconds)
                        throws Exception {
                MvcResult result = mockMvc.perform(post("/api/quiz/questions/" + question.getId() + "/answer").with(as)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body(option, seconds)))
                                .andExpect(status().isOk()).andReturn();
                return objectMapper.readTree(result.getResponse().getContentAsString());
        }

        private String body(QuizAnswerOption option, int seconds) {
                return "{\"selectedOptionId\": " + option.getId() + ", \"timeTakenSeconds\": " + seconds + "}";
        }

        /** One entry per progress row of the user, encoded as attempted * 1000 + correct. */
        private int[] progressRows(Long userId) {
                entityManager.flush();
                return jdbcTemplate.query(
                                "SELECT questions_attempted, correct_answers FROM user_category_progress WHERE user_id = ? ORDER BY id",
                                (rs, row) -> rs.getInt(1) * 1000 + rs.getInt(2), userId)
                                .stream().mapToInt(Integer::intValue).toArray();
        }

        private int historyRows(Long userId) {
                entityManager.flush();
                return jdbcTemplate.queryForObject(
                                "SELECT COUNT(*) FROM user_question_history WHERE user_id = ?", Integer.class, userId);
        }

        private QuizAnswerOption correctOption(QuizQuestion question) {
                return question.getOptions().stream().filter(QuizAnswerOption::getIsCorrect).findFirst().orElseThrow();
        }

        private QuizAnswerOption wrongOption(QuizQuestion question) {
                return question.getOptions().stream().filter(o -> !o.getIsCorrect()).findFirst().orElseThrow();
        }

        private QuizAnswerOption option(QuizQuestion question, String label, boolean correct, int order) {
                QuizAnswerOption option = new QuizAnswerOption();
                option.setQuestion(question);
                option.setOptionTextEn(label + " Option");
                option.setOptionTextAr("الخيار " + label);
                option.setOptionTextNl("Optie " + label);
                option.setOptionTextFr("Option " + label);
                option.setIsCorrect(correct);
                option.setDisplayOrder(order);
                return option;
        }
}
