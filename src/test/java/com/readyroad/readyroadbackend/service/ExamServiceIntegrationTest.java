package com.readyroad.readyroadbackend.service;

import com.readyroad.readyroadbackend.BaseIntegrationTest; // ✅ Add this import
import com.readyroad.readyroadbackend.domain.entity.ExamSimulation;
import com.readyroad.readyroadbackend.domain.entity.ExamSimulationQuestion;
import com.readyroad.readyroadbackend.domain.entity.QuizAnswerOption;
import com.readyroad.readyroadbackend.domain.entity.QuizQuestion;
import com.readyroad.readyroadbackend.domain.repository.ExamSimulationQuestionRepository;
import com.readyroad.readyroadbackend.domain.repository.ExamSimulationRepository;
import com.readyroad.readyroadbackend.domain.repository.QuizQuestionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.readyroad.readyroadbackend.dto.exam.ExamStartResponse;
import com.readyroad.readyroadbackend.exception.ActiveExamAlreadyExistsException;
import com.readyroad.readyroadbackend.exception.ExamQuestionPoolUnavailableException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.*;

/**
 * Integration Test for Exam Simulation - Story A1
 * Tests the complete flow of starting a 50-question exam
 */
@SpringBootTest
@Transactional // ✅ Keep this
@ActiveProfiles("test")
class ExamServiceIntegrationTest extends BaseIntegrationTest { // ✅ Changed from: class ExamServiceIntegrationTest {

    @Autowired
    private ExamService examService;

    @Autowired
    private ExamSimulationRepository examRepository;

    @Autowired
    private ExamSimulationQuestionRepository examQuestionRepository;

    @Autowired
    private QuizQuestionRepository quizQuestionRepository;

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private ObjectMapper objectMapper;

    private Long testUserId;

    @BeforeEach
    void setUp() {
        testUserId = getOrCreateTestUser("exam-service-user");

        // ✅ BaseIntegrationTest already seeded 200 PUBLISHED questions
        long questionCount = quizQuestionRepository.count();
        assertThat(questionCount).isGreaterThanOrEqualTo(50)
                .as("BaseIntegrationTest should have seeded at least 50 questions");
    }

    @Test
    @DisplayName("Story A1: Start exam creates exactly 50 questions")
    void testStartExamCreates50Questions() {
        // When
        ExamSimulation exam = examService.startExamSimulation(testUserId);

        // Then
        assertThat(exam).isNotNull();
        assertThat(exam.getId()).isNotNull();
        assertThat(exam.getUserId()).isEqualTo(testUserId);
        assertThat(exam.getTotalQuestions()).isEqualTo(50);
        assertThat(exam.getStatus()).isEqualTo(ExamSimulation.ExamStatus.IN_PROGRESS);
        assertThat(exam.getStartedAt()).isNotNull();
        assertThat(exam.getExpiresAt()).isNotNull();
        assertThat(exam.getExpiresAt()).isAfter(exam.getStartedAt());

        // Verify questions linked
        List<ExamSimulationQuestion> questions = examQuestionRepository.findByExamIdOrderByQuestionOrder(exam.getId());
        assertThat(questions).hasSize(50);
        assertThat(questions).extracting(ExamSimulationQuestion::getQuestionId).doesNotHaveDuplicates();

        Map<QuizQuestion.DifficultyLevel, Long> difficultyCounts = questions.stream()
                .map(ExamSimulationQuestion::getQuestionId)
                .map(questionId -> quizQuestionRepository.findById(questionId).orElseThrow())
                .collect(Collectors.groupingBy(QuizQuestion::getDifficultyLevel, Collectors.counting()));
        assertThat(difficultyCounts).containsExactlyInAnyOrderEntriesOf(Map.of(
                QuizQuestion.DifficultyLevel.EASY, 15L,
                QuizQuestion.DifficultyLevel.MEDIUM, 20L,
                QuizQuestion.DifficultyLevel.HARD, 15L));

        // Verify question order is sequential
        for (int i = 0; i < 50; i++) {
            assertThat(questions.get(i).getQuestionOrder()).isEqualTo(i + 1);
        }
    }

    @Test
    @DisplayName("Story A1: Cannot start exam when one is active")
    void testCannotStartExamWhenOneIsActive() {
        // Given - Start first exam
        ExamSimulation firstExam = examService.startExamSimulation(testUserId);
        assertThat(firstExam).isNotNull();

        // When/Then - Try to start second exam
        assertThatThrownBy(() -> examService.startExamSimulation(testUserId))
                .isInstanceOf(ActiveExamAlreadyExistsException.class)
                .hasMessageContaining("already has an active exam");
    }

    @Test
    @DisplayName("Story A1: Insufficient questions throws exception")
    void testInsufficientQuestions() {
        // Given - Delete most questions, leaving only 30
        List<QuizQuestion> allQuestions = quizQuestionRepository.findAll();
        List<QuizQuestion> toDelete = allQuestions.subList(30, allQuestions.size());
        quizQuestionRepository.deleteAll(toDelete);

        // When/Then
        assertThatThrownBy(() -> examService.startExamSimulation(testUserId))
                .isInstanceOf(ExamQuestionPoolUnavailableException.class)
                .satisfies(error -> {
                    ExamQuestionPoolUnavailableException unavailable =
                            (ExamQuestionPoolUnavailableException) error;
                    assertThat(unavailable.getRequiredQuestions()).isEqualTo(50);
                    assertThat(unavailable.getEligibleCapacity()).isEqualTo(30);
                });
    }

    @Test
    @DisplayName("Story A1: All questions have 2-3 options")
    void testAllQuestionsHave2to3Options() {
        // Given: a generated exam
        ExamSimulation exam = examService.startExamSimulation(testUserId);

        // When: each delivered question is inspected again from the database. Clearing the
        // persistence context makes the options load lazily, exactly as production code sees them.
        entityManager.flush();
        entityManager.clear();
        List<ExamSimulationQuestion> delivered = examQuestionRepository.findByExamIdOrderByQuestionOrder(exam.getId());

        // Then: every delivered question has two or three eligible options, exactly one of them correct
        assertThat(delivered).hasSize(50);
        for (ExamSimulationQuestion item : delivered) {
            QuizQuestion question = quizQuestionRepository.findById(item.getQuestionId()).orElseThrow();
            List<QuizAnswerOption> eligible = question.getDeliverableOptions();
            assertThat(eligible)
                    .as("eligible options of delivered question %d", question.getId())
                    .hasSizeBetween(2, 3);
            assertThat(eligible.stream().filter(QuizAnswerOption::getIsCorrect).count())
                    .as("correct options of delivered question %d", question.getId())
                    .isEqualTo(1L);
        }
    }

    @Test
    @DisplayName("Story A1: Delivered exam questions do not reveal the correct answer")
    void testDeliveredPayloadDoesNotRevealCorrectAnswers() throws Exception {
        // When: the learner payload of a new exam is built
        ExamStartResponse response = examService.startExamResponse(testUserId);
        JsonNode json = objectMapper.valueToTree(response);

        // Then: it has 50 questions and no field name anywhere mentions correctness
        assertThat(json.path("questions")).hasSize(50);
        List<String> fieldNames = new java.util.ArrayList<>();
        collectFieldNames(json, fieldNames);
        assertThat(fieldNames).isNotEmpty();
        assertThat(fieldNames).noneMatch(name -> name.toLowerCase().contains("correct"));
    }

    private static void collectFieldNames(JsonNode node, List<String> into) {
        node.fieldNames().forEachRemaining(into::add);
        node.forEach(child -> collectFieldNames(child, into));
    }

    @Test
    @DisplayName("Story A1: Can check if user can start exam")
    void testCanStartExam() {
        // Initially can start
        assertThat(examService.canStartExam(testUserId)).isTrue();

        // After starting, cannot start
        ExamSimulation exam = examService.startExamSimulation(testUserId);
        assertThat(exam).isNotNull();
        assertThat(examService.canStartExam(testUserId)).isFalse();
    }

    @Test
    @DisplayName("Story A1: canStartExam auto-expires stale in-progress exam")
    void testCanStartExamAutoExpiresStaleExam() {
        ExamSimulation exam = examService.startExamSimulation(testUserId);
        exam.setExpiresAt(Instant.now().minusSeconds(60));
        examRepository.saveAndFlush(exam);

        assertThat(examService.canStartExam(testUserId)).isTrue();

        ExamSimulation refreshed = examRepository.findById(exam.getId()).orElseThrow();
        assertThat(refreshed.getStatus()).isEqualTo(ExamSimulation.ExamStatus.EXPIRED);
    }

    @Test
    @DisplayName("Story A1: Get active exam returns correct exam")
    void testGetActiveExam() {
        // Initially no active exam
        assertThat(examService.getActiveExam(testUserId)).isNull();

        // After starting
        ExamSimulation exam = examService.startExamSimulation(testUserId);
        ExamSimulation activeExam = examService.getActiveExam(testUserId);

        assertThat(activeExam).isNotNull();
        assertThat(activeExam.getId()).isEqualTo(exam.getId());
    }

    @Test
    @DisplayName("Story A1: getActiveExam returns null and expires stale exam")
    void testGetActiveExamAutoExpiresStaleExam() {
        ExamSimulation exam = examService.startExamSimulation(testUserId);
        exam.setExpiresAt(Instant.now().minusSeconds(60));
        examRepository.saveAndFlush(exam);

        assertThat(examService.getActiveExam(testUserId)).isNull();

        ExamSimulation refreshed = examRepository.findById(exam.getId()).orElseThrow();
        assertThat(refreshed.getStatus()).isEqualTo(ExamSimulation.ExamStatus.EXPIRED);
    }
}
