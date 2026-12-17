package com.readyroad.readyroadbackend.integration.phase6;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.readyroad.readyroadbackend.domain.entity.Category;
import com.readyroad.readyroadbackend.domain.entity.ExamSimulation;
import com.readyroad.readyroadbackend.domain.entity.ExamSimulationAnswer;
import com.readyroad.readyroadbackend.domain.entity.ExamSimulationQuestion;
import com.readyroad.readyroadbackend.domain.entity.QuizAnswerOption;
import com.readyroad.readyroadbackend.domain.entity.QuizQuestion;
import com.readyroad.readyroadbackend.domain.entity.RoadSign;
import com.readyroad.readyroadbackend.domain.entity.User;
import com.readyroad.readyroadbackend.domain.enums.SignCategory;
import com.readyroad.readyroadbackend.domain.repository.CategoryRepository;
import com.readyroad.readyroadbackend.domain.repository.ExamSimulationAnswerRepository;
import com.readyroad.readyroadbackend.domain.repository.ExamSimulationQuestionRepository;
import com.readyroad.readyroadbackend.domain.repository.ExamSimulationRepository;
import com.readyroad.readyroadbackend.domain.repository.QuizQuestionRepository;
import com.readyroad.readyroadbackend.domain.repository.RoadSignRepository;
import com.readyroad.readyroadbackend.domain.repository.UserRepository;
import com.readyroad.readyroadbackend.payment.EntitlementStatus;
import com.readyroad.readyroadbackend.payment.UserEntitlement;
import com.readyroad.readyroadbackend.payment.UserEntitlementRepository;
import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import com.readyroad.readyroadbackend.testsupport.TestUsers;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.web.context.WebApplicationContext;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 6: exam expiry is enforced consistently at the HTTP boundary.
 *
 * <p>The class is deliberately not {@code @Transactional}: every fixture is
 * committed, so the database state is read through a connection that is
 * independent of the one the request used. Each test removes its own rows.
 */
@SpringBootTest
@ActiveProfiles("test")
@ContextConfiguration(initializers = PostgresTestDatabase.class)
@TestPropertySource(properties = "spring.security.mode=dev")
@DisplayName("Phase 6: Time Expiry Consistency (API-Based)")
public class Phase6TimeExpiryConsistencyBDDTest {

        @Autowired
        private WebApplicationContext context;
        @Autowired
        private ObjectMapper objectMapper;
        @Autowired
        private JdbcTemplate jdbcTemplate;
        @Autowired
        private UserRepository userRepository;
        @Autowired
        private UserEntitlementRepository entitlementRepository;
        @Autowired
        private ExamSimulationRepository examRepository;
        @Autowired
        private ExamSimulationQuestionRepository examQuestionRepository;
        @Autowired
        private ExamSimulationAnswerRepository answerRepository;
        @Autowired
        private QuizQuestionRepository quizQuestionRepository;
        @Autowired
        private CategoryRepository categoryRepository;
        @Autowired
        private RoadSignRepository roadSignRepository;

        private MockMvc mockMvc;
        private Long ownerId;
        private RequestPostProcessor owner;
        private Category category;
        private RoadSign sign;
        private final List<QuizQuestion> questions = new ArrayList<>();
        private final List<Long> examIds = new ArrayList<>();
        private final List<Long> strangerIds = new ArrayList<>();

        @BeforeEach
        void setUp() {
                mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();

                // Given: an authenticated exam owner with full access, so the
                // free-preview paywall cannot pause the exam clock.
                ownerId = TestUsers.create(userRepository);
                User user = userRepository.findById(ownerId).orElseThrow();
                owner = authentication(new UsernamePasswordAuthenticationToken(user, null, user.getAuthorities()));

                UserEntitlement entitlement = new UserEntitlement();
                entitlement.setUserId(ownerId);
                entitlement.setStatus(EntitlementStatus.ACTIVE);
                entitlement.setExpiresAt(Instant.now().plus(Duration.ofHours(1)));
                entitlementRepository.saveAndFlush(entitlement);

                String suffix = String.valueOf(System.nanoTime() % 10_000_000L);
                category = new Category();
                category.setCode("X" + suffix);
                category.setNameEn("Expiry Test Category");
                category.setNameAr("فئة اختبار الانتهاء");
                category.setNameNl("Vervaltestcategorie");
                category.setNameFr("Catégorie de test d'expiration");
                category.setIsActive(true);
                category = categoryRepository.save(category);

                sign = new RoadSign();
                sign.setSignCode("X" + suffix);
                sign.setNormalizedSignCode("X" + suffix);
                sign.setNameEn("Expiry Test Sign");
                sign.setNameAr("علامة اختبار الانتهاء");
                sign.setNameNl("Verval testteken");
                sign.setNameFr("Signe de test d'expiration");
                sign.setCategory(SignCategory.DANGER);
                sign.setImagePath("/images/signs/test.png");
                sign.setIsActive(true);
                sign = roadSignRepository.save(sign);
        }

        @AfterEach
        void cleanUp() {
                for (Long examId : examIds) {
                        answerRepository.deleteAll(answerRepository.findByExamId(examId));
                        examQuestionRepository.deleteAll(examQuestionRepository.findByExamIdOrderByQuestionOrder(examId));
                        examRepository.deleteById(examId);
                }
                quizQuestionRepository.deleteAll(questions);
                roadSignRepository.delete(sign);
                categoryRepository.delete(category);
                entitlementRepository.deleteById(ownerId);
                userRepository.deleteById(ownerId);
                strangerIds.forEach(userRepository::deleteById);
        }

        @Test
        @DisplayName("Scenario: Reject an answer after exam expiry")
        void answerAfterExpiryIsRejectedWithConflict() throws Exception {
                // Given: a valid exam question and answer option, and the exam deadline has passed
                ExamSimulation exam = createExam(Instant.now().minus(Duration.ofMinutes(5)), 1);
                QuizQuestion question = questions.get(0);

                // When: the owner submits an answer
                MvcResult result = submitAnswer(exam, question, correctOption(question)).andReturn();

                // Then: the API returns HTTP 409 and the error is ExamExpiredException
                assertThat(result.getResponse().getStatus()).isEqualTo(409);
                assertThat(json(result).path("error").asText()).isEqualTo("ExamExpiredException");
                assertThat(json(result).path("message").asText().toLowerCase()).contains("expir");

                // And: no new answer is persisted
                assertThat(answerRepository.countByExamId(exam.getId())).isZero();
        }

        @Test
        @DisplayName("Scenario: Protect incomplete exam results")
        void expiredExamResultsAreRejectedAsNotCompleted() throws Exception {
                // Given: an authenticated owner of an expired exam
                ExamSimulation exam = createExam(Instant.now().minus(Duration.ofMinutes(5)), 1);

                // When: the owner requests detailed results
                MvcResult result = mockMvc.perform(get("/api/exams/simulations/" + exam.getId() + "/results")
                                .with(owner))
                                .andReturn();

                // Then: the API returns HTTP 400 and the error is ExamNotCompletedException
                assertThat(result.getResponse().getStatus()).isEqualTo(400);
                assertThat(json(result).path("error").asText()).isEqualTo("ExamNotCompletedException");
        }

        @Test
        @DisplayName("Scenario: Enforce expiry at the API boundary")
        void answersAreRejectedAfterTheExamExpiresAndExistingAnswersStay() throws Exception {
                // Given: a valid authenticated exam attempt with one accepted answer
                ExamSimulation exam = createExam(Instant.now().plus(Duration.ofMinutes(10)), 1);
                QuizQuestion question = questions.get(0);
                QuizAnswerOption wrongOption = wrongOption(question);
                submitAnswer(exam, question, wrongOption).andExpect(status().isOk());

                // When: the exam expires
                ExamSimulation running = examRepository.findById(exam.getId()).orElseThrow();
                running.setExpiresAt(Instant.now().minus(Duration.ofMinutes(1)));
                examRepository.saveAndFlush(running);

                // Then: further answer submissions are rejected
                MvcResult late = submitAnswer(exam, question, correctOption(question)).andReturn();
                assertThat(late.getResponse().getStatus()).isEqualTo(409);
                assertThat(json(late).path("error").asText()).isEqualTo("ExamExpiredException");

                // And: existing answers remain unchanged
                ExamSimulationAnswer stored = answerRepository
                                .findByExamIdAndQuestionId(exam.getId(), question.getId()).orElseThrow();
                assertThat(answerRepository.countByExamId(exam.getId())).isEqualTo(1);
                assertThat(stored.getSelectedOption().getId()).isEqualTo(wrongOption.getId());
        }

        @Test
        @DisplayName("Scenario: Persist expiry across transaction boundaries")
        void expiredStatusSurvivesTheRejectedRequest() throws Exception {
                // Given: a committed expired exam fixture still marked IN_PROGRESS
                ExamSimulation exam = createExam(Instant.now().minus(Duration.ofMinutes(5)), 1);
                assertThat(statusInDatabase(exam)).isEqualTo("IN_PROGRESS");

                // When: the API rejects a late answer
                QuizQuestion question = questions.get(0);
                submitAnswer(exam, question, correctOption(question)).andExpect(status().isConflict());

                // Then: an independent database read verifies the persisted exam status
                assertThat(statusInDatabase(exam)).isEqualTo("EXPIRED");
        }

        @Test
        @DisplayName("Scenario: A paused exam preserves its remaining time")
        void checkoutWaitingDoesNotConsumeActiveTime() throws Exception {
                // Given: a preview exam paused at the paywall, whose wall-clock deadline has passed,
                // and an owner who has not (yet) obtained full access
                entitlementRepository.deleteById(ownerId);
                ExamSimulation exam = createPausedExam(Duration.ofSeconds(90), Duration.ofSeconds(30));
                ExamSimulation before = examRepository.findById(exam.getId()).orElseThrow();
                QuizQuestion question = questions.get(0);

                // When: the owner tries to answer
                MvcResult result = submitAnswer(exam, question, correctOption(question)).andReturn();

                // Then: the paywall answers, not the expiry; the paused clock is untouched
                assertThat(result.getResponse().getStatus()).isEqualTo(403);
                assertThat(json(result).path("error").asText()).isEqualTo("FreeExamLimitReachedException");
                ExamSimulation after = examRepository.findById(exam.getId()).orElseThrow();
                assertThat(after.getStatus()).isEqualTo(ExamSimulation.ExamStatus.IN_PROGRESS);
                assertThat(after.getExpiresAt()).isEqualTo(before.getExpiresAt());
                assertThat(after.getPaywallPausedSeconds()).isZero();
                assertThat(after.getFullAccessResumedAt()).isNull();
                assertThat(answerRepository.countByExamId(exam.getId())).isZero();
        }

        @Test
        @DisplayName("Scenario: Full access resumes a genuinely paused exam, and repeated use does not inflate time")
        void fullAccessResumesOnceAndKeepsTheRemainingTime() throws Exception {
                // Given: a paused exam with 60 seconds of active time left, and an owner with full access
                ExamSimulation exam = createPausedExam(Duration.ofSeconds(90), Duration.ofSeconds(30));
                ExamSimulation before = examRepository.findById(exam.getId()).orElseThrow();
                QuizQuestion question = questions.get(0);

                // When: the exam is resumed by the first answer
                submitAnswer(exam, question, wrongOption(question)).andExpect(status().isOk());

                // Then: the deadline moved by exactly the recorded pause and the resume time is stored
                ExamSimulation resumed = examRepository.findById(exam.getId()).orElseThrow();
                assertThat(resumed.getStatus()).isEqualTo(ExamSimulation.ExamStatus.IN_PROGRESS);
                assertThat(resumed.getFullAccessResumedAt()).isNotNull();
                assertThat(resumed.getPaywallPausedSeconds()).isBetween(90L, 93L);
                assertThat(resumed.getExpiresAt())
                                .isEqualTo(before.getExpiresAt().plusSeconds(resumed.getPaywallPausedSeconds()));
                assertThat(resumed.getExpiresAt()).isAfter(Instant.now().plusSeconds(50));

                // When: further answers arrive on the already resumed exam
                submitAnswer(exam, question, correctOption(question)).andExpect(status().isOk());

                // Then: nothing is extended again
                ExamSimulation again = examRepository.findById(exam.getId()).orElseThrow();
                assertThat(again.getExpiresAt()).isEqualTo(resumed.getExpiresAt());
                assertThat(again.getPaywallPausedSeconds()).isEqualTo(resumed.getPaywallPausedSeconds());
                assertThat(again.getFullAccessResumedAt()).isEqualTo(resumed.getFullAccessResumedAt());
        }

        @Test
        @DisplayName("Scenario: Expired question presentation preserves consistency")
        void presentationAfterExpiryIsRejectedAndNothingIsRecorded() throws Exception {
                // Given: an expired exam attempt
                ExamSimulation exam = createExam(Instant.now().minus(Duration.ofMinutes(5)), 1);
                QuizQuestion question = questions.get(0);

                // When: question presentation is requested
                MvcResult result = mockMvc.perform(post(questionPath(exam, question, "presented")).with(owner))
                                .andReturn();

                // Then: the canonical expiry contract is enforced and nothing is persisted but EXPIRED
                assertThat(result.getResponse().getStatus()).isEqualTo(409);
                assertThat(json(result).path("error").asText()).isEqualTo("ExamExpiredException");
                assertThat(statusInDatabase(exam)).isEqualTo("EXPIRED");
                assertThat(examQuestionRepository.findByExamIdAndQuestionId(exam.getId(), question.getId())
                                .orElseThrow().getPresentedAt()).isNull();
        }

        @Test
        @DisplayName("Scenario: Expired question timeout preserves consistency")
        void timeoutAfterExpiryIsRejectedAndNothingIsRecorded() throws Exception {
                // Given: an expired exam attempt
                ExamSimulation exam = createExam(Instant.now().minus(Duration.ofMinutes(5)), 1);
                QuizQuestion question = questions.get(0);

                // When: question timeout is requested
                MvcResult result = mockMvc.perform(post(questionPath(exam, question, "timeout")).with(owner))
                                .andReturn();

                // Then: the canonical expiry contract is enforced, no answer or timeout row exists
                assertThat(result.getResponse().getStatus()).isEqualTo(409);
                assertThat(json(result).path("error").asText()).isEqualTo("ExamExpiredException");
                assertThat(statusInDatabase(exam)).isEqualTo("EXPIRED");
                assertThat(answerRepository.countByExamId(exam.getId())).isZero();
                assertThat(examQuestionRepository.findByExamIdAndQuestionId(exam.getId(), question.getId())
                                .orElseThrow().getPresentedAt()).isNull();
        }

        @Test
        @DisplayName("Scenario: Another user cannot modify an expired exam")
        void anotherUserCannotMutateTheExam() throws Exception {
                // Given: an expired exam that belongs to someone else
                ExamSimulation exam = createExam(Instant.now().minus(Duration.ofMinutes(5)), 1);
                QuizQuestion question = questions.get(0);
                Long strangerId = TestUsers.create(userRepository);
                strangerIds.add(strangerId);
                User stranger = userRepository.findById(strangerId).orElseThrow();
                RequestPostProcessor strangerAuth = authentication(
                                new UsernamePasswordAuthenticationToken(stranger, null, stranger.getAuthorities()));

                // When: the stranger attempts each exam mutation
                String answerBody = "{\"selectedOptionId\": " + correctOption(question).getId() + "}";
                mockMvc.perform(post(questionPath(exam, question, "answer")).with(strangerAuth)
                                .contentType(MediaType.APPLICATION_JSON).content(answerBody))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post(questionPath(exam, question, "presented")).with(strangerAuth))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post(questionPath(exam, question, "timeout")).with(strangerAuth))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/exams/simulations/" + exam.getId() + "/abandon").with(strangerAuth))
                                .andExpect(status().isForbidden());

                // Then: every request was rejected and the exam was not changed at all
                assertThat(statusInDatabase(exam)).isEqualTo("IN_PROGRESS");
                assertThat(answerRepository.countByExamId(exam.getId())).isZero();
                assertThat(examQuestionRepository.findByExamIdAndQuestionId(exam.getId(), question.getId())
                                .orElseThrow().getPresentedAt()).isNull();
        }

        @Test
        @DisplayName("Edge: resuming with under one second of active time left ends EXPIRED with consistent timing")
        void resumeWithNoActiveTimeLeftIsExpiredAndConsistent() throws Exception {
                // Given: a paused exam with zero active time left, and an owner who now has full access.
                // The resume shifts the deadline by whole seconds only, so the exam is already past it.
                Instant paywallReachedAt = Instant.now().minusMillis(5700).truncatedTo(java.time.temporal.ChronoUnit.MICROS);
                ExamSimulation exam = createExam(paywallReachedAt, 1);
                markPaused(exam, paywallReachedAt);
                QuizQuestion question = questions.get(0);

                // When: the presentation of a question is recorded
                MvcResult result = mockMvc.perform(post(questionPath(exam, question, "presented")).with(owner))
                                .andReturn();

                // Then: the expiry contract holds and the persisted resume bookkeeping is consistent
                assertThat(result.getResponse().getStatus()).isEqualTo(409);
                assertThat(json(result).path("error").asText()).isEqualTo("ExamExpiredException");
                ExamSimulation stored = examRepository.findById(exam.getId()).orElseThrow();
                assertThat(stored.getStatus()).isEqualTo(ExamSimulation.ExamStatus.EXPIRED);
                assertThat(stored.getFullAccessResumedAt()).isNotNull();
                assertThat(stored.getExpiresAt())
                                .isEqualTo(paywallReachedAt.plusSeconds(stored.getPaywallPausedSeconds()));
                assertThat(examQuestionRepository.findByExamIdAndQuestionId(exam.getId(), question.getId())
                                .orElseThrow().getPresentedAt()).isNull();
                assertThat(answerRepository.countByExamId(exam.getId())).isZero();
        }

        // ------------------------------------------- paywall persistence (DC-6.10A)

        @Test
        @DisplayName("Scenario: Paywall pause survives transaction completion")
        void paywallEnteredByARestrictedRequestIsPersisted() throws Exception {
                // Given: a learner whose access ended after the free section, with one finalized answer
                // and an exam that is not yet paused
                ExamSimulation exam = examWithOneFinalizedAnswerAndNoFullAccess();
                Instant deadlineBefore = examRepository.findById(exam.getId()).orElseThrow().getExpiresAt();

                // When: the learner asks for the next protected question
                MvcResult result = mockMvc.perform(post(questionPath(exam, questions.get(1), "presented")).with(owner))
                                .andReturn();

                // Then: the API returns the canonical paywall response
                assertThat(result.getResponse().getStatus()).isEqualTo(403);
                assertThat(json(result).path("error").asText()).isEqualTo("FreeExamLimitReachedException");

                // And: an independent connection sees the pause, with the deadline never extended
                Instant pausedAt = paywallReachedAtInDatabase(exam);
                assertThat(pausedAt).as("paywall_reached_at must be committed").isNotNull();
                ExamSimulation stored = examRepository.findById(exam.getId()).orElseThrow();
                assertThat(stored.getStatus()).isEqualTo(ExamSimulation.ExamStatus.IN_PROGRESS);
                assertThat(stored.getFullAccessResumedAt()).isNull();
                assertThat(stored.getExpiresAt()).isBeforeOrEqualTo(deadlineBefore);
        }

        @Test
        @DisplayName("Scenario: Repeated paywall requests are idempotent and write nothing unauthorized")
        void repeatedRestrictedRequestsKeepTheOriginalPause() throws Exception {
                // Given: a learner without full access whose first restricted request paused the exam
                ExamSimulation exam = examWithOneFinalizedAnswerAndNoFullAccess();
                QuizQuestion protectedQuestion = questions.get(1);
                mockMvc.perform(post(questionPath(exam, protectedQuestion, "presented")).with(owner))
                                .andExpect(status().isForbidden());
                Instant firstPause = paywallReachedAtInDatabase(exam);
                assertThat(firstPause).as("the first restricted request must commit the pause").isNotNull();
                Instant firstDeadline = examRepository.findById(exam.getId()).orElseThrow().getExpiresAt();

                // When: the same and other restricted actions are requested again
                mockMvc.perform(post(questionPath(exam, protectedQuestion, "presented")).with(owner))
                                .andExpect(status().isForbidden());
                submitAnswer(exam, protectedQuestion, correctOption(protectedQuestion))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post(questionPath(exam, protectedQuestion, "timeout")).with(owner))
                                .andExpect(status().isForbidden());

                // Then: the original pause and deadline are unchanged
                assertThat(paywallReachedAtInDatabase(exam)).isEqualTo(firstPause);
                ExamSimulation stored = examRepository.findById(exam.getId()).orElseThrow();
                assertThat(stored.getExpiresAt()).isEqualTo(firstDeadline);
                assertThat(stored.getPaywallPausedSeconds()).isZero();
                assertThat(stored.getFullAccessResumedAt()).isNull();

                // And: no unauthorized answer or presentation was created
                assertThat(answerRepository.countByExamId(exam.getId())).isEqualTo(1);
                assertThat(examQuestionRepository.findByExamIdAndQuestionId(exam.getId(), protectedQuestion.getId())
                                .orElseThrow().getPresentedAt()).isNull();
        }

        @Test
        @DisplayName("Scenario: Full access resumes the paused exam once, without inflating the deadline")
        void accessGrantedAfterAPersistedPauseResumesExactlyOnce() throws Exception {
                // Given: an exam paused by a restricted request
                ExamSimulation exam = examWithOneFinalizedAnswerAndNoFullAccess();
                QuizQuestion protectedQuestion = questions.get(1);
                mockMvc.perform(post(questionPath(exam, protectedQuestion, "presented")).with(owner))
                                .andExpect(status().isForbidden());
                Instant pausedDeadline = examRepository.findById(exam.getId()).orElseThrow().getExpiresAt();

                // When: full access is granted and the learner resumes, twice
                grantFullAccess();
                mockMvc.perform(post(questionPath(exam, protectedQuestion, "presented")).with(owner))
                                .andExpect(status().is2xxSuccessful());
                ExamSimulation resumed = examRepository.findById(exam.getId()).orElseThrow();
                mockMvc.perform(post(questionPath(exam, protectedQuestion, "presented")).with(owner))
                                .andExpect(status().is2xxSuccessful());

                // Then: the deadline moved only by the recorded pause, and the second resume changed nothing
                assertThat(resumed.getFullAccessResumedAt()).isNotNull();
                assertThat(resumed.getExpiresAt())
                                .isEqualTo(pausedDeadline.plusSeconds(resumed.getPaywallPausedSeconds()));
                ExamSimulation again = examRepository.findById(exam.getId()).orElseThrow();
                assertThat(again.getExpiresAt()).isEqualTo(resumed.getExpiresAt());
                assertThat(again.getPaywallPausedSeconds()).isEqualTo(resumed.getPaywallPausedSeconds());
                assertThat(again.getFullAccessResumedAt()).isEqualTo(resumed.getFullAccessResumedAt());
        }

        // ---------------------------------------------------------------- helpers

        /** Three questions in one category (free section = 1), the first already answered, owner has no entitlement. */
        private ExamSimulation examWithOneFinalizedAnswerAndNoFullAccess() {
                entitlementRepository.deleteById(ownerId);
                ExamSimulation exam = createExam(Instant.now().plus(Duration.ofMinutes(10)), 3);
                QuizQuestion first = questions.get(0);
                ExamSimulationAnswer answer = new ExamSimulationAnswer();
                answer.setExam(exam);
                answer.setQuestion(first);
                answer.setSelectedOption(correctOption(first));
                answer.setCorrectOption(correctOption(first));
                answer.setIsCorrect(true);
                answer.setTimeTakenSeconds(5);
                answer.setAnsweredAt(Instant.now());
                answerRepository.saveAndFlush(answer);
                return exam;
        }

        private void grantFullAccess() {
                UserEntitlement entitlement = new UserEntitlement();
                entitlement.setUserId(ownerId);
                entitlement.setStatus(EntitlementStatus.ACTIVE);
                entitlement.setExpiresAt(Instant.now().plus(Duration.ofHours(1)));
                entitlementRepository.saveAndFlush(entitlement);
        }

        private Instant paywallReachedAtInDatabase(ExamSimulation exam) {
                java.sql.Timestamp value = jdbcTemplate.queryForObject(
                                "SELECT paywall_reached_at FROM exam_simulations WHERE id = ?",
                                java.sql.Timestamp.class, exam.getId());
                return value == null ? null : value.toInstant();
        }

        private String questionPath(ExamSimulation exam, QuizQuestion question, String action) {
                return "/api/exams/simulations/" + exam.getId() + "/questions/" + question.getId() + "/" + action;
        }

        /** A preview exam frozen at the paywall {@code pausedFor} ago; its deadline passed {@code overdueBy} ago. */
        private ExamSimulation createPausedExam(Duration pausedFor, Duration overdueBy) {
                Instant now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
                ExamSimulation exam = createExam(now.minus(overdueBy), 1);
                markPaused(exam, now.minus(pausedFor));
                return exam;
        }

        private void markPaused(ExamSimulation exam, Instant paywallReachedAt) {
                ExamSimulation stored = examRepository.findById(exam.getId()).orElseThrow();
                stored.setPreviewAttempt(true);
                stored.setPaywallReachedAt(paywallReachedAt);
                examRepository.saveAndFlush(stored);
        }

        private org.springframework.test.web.servlet.ResultActions submitAnswer(
                        ExamSimulation exam, QuizQuestion question, QuizAnswerOption option) throws Exception {
                return mockMvc.perform(post("/api/exams/simulations/" + exam.getId()
                                + "/questions/" + question.getId() + "/answer")
                                .with(owner)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"selectedOptionId\": " + option.getId() + "}"));
        }

        private JsonNode json(MvcResult result) throws Exception {
                return objectMapper.readTree(result.getResponse().getContentAsString());
        }

        private String statusInDatabase(ExamSimulation exam) {
                return jdbcTemplate.queryForObject(
                                "SELECT status FROM exam_simulations WHERE id = ?", String.class, exam.getId());
        }

        private QuizAnswerOption correctOption(QuizQuestion question) {
                return question.getOptions().stream().filter(QuizAnswerOption::getIsCorrect).findFirst().orElseThrow();
        }

        private QuizAnswerOption wrongOption(QuizQuestion question) {
                return question.getOptions().stream().filter(o -> !o.getIsCorrect()).findFirst().orElseThrow();
        }

        private ExamSimulation createExam(Instant expiresAt, int questionCount) {
                ExamSimulation exam = new ExamSimulation();
                exam.setUserId(ownerId);
                exam.setStartedAt(Instant.now().minus(Duration.ofHours(1)));
                exam.setExpiresAt(expiresAt);
                exam.setTotalQuestions(50); // chk_exam_total_questions requires the full theory length
                exam.setStatus(ExamSimulation.ExamStatus.IN_PROGRESS);
                exam = examRepository.saveAndFlush(exam);
                examIds.add(exam.getId());

                for (int order = 1; order <= questionCount; order++) {
                        QuizQuestion question = createQuestion(order);
                        ExamSimulationQuestion link = new ExamSimulationQuestion();
                        link.setExam(exam);
                        link.setQuestionId(question.getId());
                        link.setQuestionOrder(order);
                        examQuestionRepository.saveAndFlush(link);
                }
                return exam;
        }

        private QuizQuestion createQuestion(int number) {
                QuizQuestion question = new QuizQuestion();
                question.setQuestionEn("Expiry test question " + number);
                question.setQuestionAr("سؤال اختبار الانتهاء " + number);
                question.setQuestionNl("Verval testvraag " + number);
                question.setQuestionFr("Question de test d'expiration " + number);
                question.setDifficultyLevel(QuizQuestion.DifficultyLevel.MEDIUM);
                question.setQuestionType(QuizQuestion.QuestionType.MULTIPLE_CHOICE);
                question.setCategory(category);
                question.setRoadSign(sign);
                question.setStatus(QuizQuestion.QuestionStatus.PUBLISHED);
                question.setPublishedAt(LocalDateTime.now().minusDays(1));
                question.setIsActive(true);
                question.getOptions().add(option(question, "A", true, 1));
                question.getOptions().add(option(question, "B", false, 2));
                QuizQuestion saved = quizQuestionRepository.saveAndFlush(question);
                questions.add(saved);
                return saved;
        }

        private QuizAnswerOption option(QuizQuestion question, String label, boolean correct, int order) {
                QuizAnswerOption option = new QuizAnswerOption();
                option.setQuestion(question);
                option.setOptionTextEn("Option " + label);
                option.setOptionTextAr("الخيار " + label);
                option.setOptionTextNl("Optie " + label);
                option.setOptionTextFr("Option " + label);
                option.setIsCorrect(correct);
                option.setDisplayOrder(order);
                return option;
        }
}
