package com.readyroad.readyroadbackend.service;

import com.readyroad.readyroadbackend.domain.entity.Category;
import com.readyroad.readyroadbackend.domain.entity.ExamSimulation;
import com.readyroad.readyroadbackend.domain.entity.ExamSimulationAnswer;
import com.readyroad.readyroadbackend.domain.entity.ExamSimulationAnswer.AnswerState;
import com.readyroad.readyroadbackend.domain.entity.ExamSimulationQuestion;
import com.readyroad.readyroadbackend.domain.entity.QuizAnswerOption;
import com.readyroad.readyroadbackend.domain.entity.QuizQuestion;
import com.readyroad.readyroadbackend.domain.entity.UserCategoryProgress;
import com.readyroad.readyroadbackend.domain.entity.User;
import com.readyroad.readyroadbackend.domain.entity.NotificationType;
import com.readyroad.readyroadbackend.domain.repository.CategoryRepository;
import com.readyroad.readyroadbackend.domain.repository.ExamSimulationAnswerRepository;
import com.readyroad.readyroadbackend.domain.repository.ExamSimulationQuestionRepository;
import com.readyroad.readyroadbackend.domain.repository.ExamSimulationRepository;
import com.readyroad.readyroadbackend.domain.repository.NotificationRepository;
import com.readyroad.readyroadbackend.domain.repository.QuizAnswerOptionRepository;
import com.readyroad.readyroadbackend.domain.repository.QuizQuestionRepository;
import com.readyroad.readyroadbackend.domain.repository.UserCategoryProgressRepository;
import com.readyroad.readyroadbackend.domain.repository.UserQuestionHistoryRepository;
import com.readyroad.readyroadbackend.domain.repository.UserWeakAreaRepository;
import com.readyroad.readyroadbackend.domain.repository.UserRepository;
import com.readyroad.readyroadbackend.dto.exam.SubmitExamAnswerRequest;
import com.readyroad.readyroadbackend.dto.exam.SubmitExamAnswerResponse;
import com.readyroad.readyroadbackend.dto.exam.ExamResultsDTO;
import com.readyroad.readyroadbackend.dto.exam.ExamStartResponse;
import com.readyroad.readyroadbackend.dto.exam.ExamAccessMode;
import com.readyroad.readyroadbackend.dto.exam.ExamAccessState;
import com.readyroad.readyroadbackend.dto.exam.CategoryBreakdownDTO;
import com.readyroad.readyroadbackend.dto.exam.IncorrectQuestionDTO;
import com.readyroad.readyroadbackend.dto.exam.AllAnsweredQuestionDTO;
import com.readyroad.readyroadbackend.dto.exam.TheoryExamQuestionSnapshot;
import com.readyroad.readyroadbackend.dto.exam.TheoryExamQuestionSnapshot.CategorySnapshot;
import com.readyroad.readyroadbackend.dto.exam.TheoryExamQuestionSnapshot.LocalizedText;
import com.readyroad.readyroadbackend.dto.exam.TheoryExamQuestionSnapshot.OptionSnapshot;
import com.readyroad.readyroadbackend.exception.ActiveExamAlreadyExistsException;
import com.readyroad.readyroadbackend.exception.ExamNotActiveException;
import com.readyroad.readyroadbackend.exception.ExamNotCompletedException;
import com.readyroad.readyroadbackend.exception.ExamNotFoundException;
import com.readyroad.readyroadbackend.exception.ExamExpiredException;
import com.readyroad.readyroadbackend.exception.InvalidAnswerException;
import com.readyroad.readyroadbackend.exception.QuestionNotFoundException;
import com.readyroad.readyroadbackend.exception.UnauthorizedException;
import com.readyroad.readyroadbackend.exception.FreeExamLimitReachedException;
import com.readyroad.readyroadbackend.mapper.ExamMapper;
import com.readyroad.readyroadbackend.storage.MediaUrlResolver;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Exam Simulation Service - Phase 5
 *
 * Implements Belgian driving license exam simulation:
 * - 50 questions per exam
 * - 15 seconds per question (12 minutes 30 seconds for 50 questions)
 * - 41/50 passing score (82%)
 * - Respects the theory-question presentation cooldown
 * - Uses adaptive difficulty (Law #2)
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ExamService {

    private final ExamSimulationRepository examRepository;
    private final CategoryRepository categoryRepository;
    private final ExamSimulationQuestionRepository examQuestionRepository;
    private final ExamSimulationAnswerRepository answerRepository; // Story A2
    private final QuizAnswerOptionRepository optionRepository; // Story A2
    private final QuizQuestionRepository questionRepository; // Story A2 - Load questions
    private final NotificationService notificationService; // Story N1: Exam result notifications
    private final NotificationRepository notificationRepository; // Dedup checks
    private final AchievementService achievementService; // Story N2: Achievement notifications
    private final UserCategoryProgressRepository progressRepository; // Dashboard progress tracking
    private final UserQuestionHistoryRepository historyRepository; // Streak & lastActivityDate tracking
    private final StreakService streakService; // Story N3: Study streak update on exam completion
    private final UserWeakAreaRepository weakAreaRepository; // Story N2: Persist weak areas on exam completion
    private final RoadSignReferenceTextResolver roadSignReferenceTextResolver;
    private final ExamMapper examMapper;
    private final BackendMessageService messages;
    private final UserRepository userRepository;
    private final TheoryExamQuestionAllocator questionAllocator;
    private final TheoryExamQuestionSnapshotService questionSnapshotService;
    private final TheoryExamAccessService examAccessService;
    private final TheoryExamPreviewCatalog previewCatalog;
    private final MediaUrlResolver mediaUrlResolver;

    private static final int EXAM_QUESTION_COUNT = 50;
    private static final int PASSING_SCORE = 41;
    private static final String HISTORY_CONTEXT_EXAM = "EXAM";
    private static final Duration THEORY_QUESTION_COOLDOWN = Duration.ofHours(8);

    /**
     * Start a new exam simulation.
     *
     * Story A1 Implementation:
     * 1. Check if user has active exam
     * 2. Generate 50 questions from the user's cooldown-eligible pool
     * 3. Create exam simulation record
     * 4. Link questions to exam
     * 5. Derive the answering window from question count × 15 seconds
     *
     * @param userId User ID
     * @return ExamSimulation entity (Controller will map to DTO)
     * @throws IllegalStateException if user already has a non-paused active exam
     * @throws IllegalStateException if insufficient questions available
     */
    @Transactional
    public ExamSimulation startExamSimulation(Long userId) {
        return startExamSimulation(userId, false);
    }

    private ExamSimulation startExamSimulation(
            Long userId,
            boolean previewAttempt) {

        log.info(
                "Starting exam simulation for user: {}, previewAttempt={}",
                userId,
                previewAttempt);

        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new IllegalArgumentException(messages.get("auth.user_not_found")));
        String languageCode = isSupportedLanguage(user.getPreferredLanguage())
                ? user.getPreferredLanguage().toLowerCase(java.util.Locale.ROOT)
                : "en";

        // AC1: Check for active exam — auto-expire stale IN_PROGRESS exams first
        ExamSimulation activeExam = examRepository
                .findByUserIdAndStatus(userId, ExamSimulation.ExamStatus.IN_PROGRESS)
                .orElse(null);

        if (activeExam != null) {
            if (isPreviewPausedAtPaywall(activeExam) && previewAttempt) {
                // The existing exam-start action is also the free-preview
                // restart action. Once the learner has declined payment,
                // abandon that paused attempt before creating a new one so
                // the category-based preview starts again at question 1.
                activeExam.setStatus(ExamSimulation.ExamStatus.ABANDONED);
                activeExam.setCompletedAt(null);
                activeExam.setCorrectAnswers(null);
                activeExam.setScorePercentage(null);
                activeExam.setTimeTakenSeconds(null);
                examRepository.save(activeExam);
                log.info(
                        "Restarting free preview after paywall: abandoned exam {} for user {}",
                        activeExam.getId(),
                        userId);
            }
            else if (Instant.now().isAfter(activeExam.getExpiresAt())) {
                // Exam time window has passed — expire it silently so user can start fresh
                log.info("Auto-expiring stale IN_PROGRESS exam {} for user {} (expired at {})",
                        activeExam.getId(), userId, activeExam.getExpiresAt());
                activeExam.setStatus(ExamSimulation.ExamStatus.EXPIRED);
                examRepository.save(activeExam);
            } else {
                // ✅ Use custom exception for proper 409 Conflict response
                throw new ActiveExamAlreadyExistsException(userId, activeExam.getId());
            }
        }

        LocalDateTime cooldownCutoff = LocalDateTime.now().minus(THEORY_QUESTION_COOLDOWN);
        TheoryExamQuestionAllocator.Allocation allocation =
                questionAllocator.allocate(userId, languageCode, cooldownCutoff);
        List<QuizQuestion> questions =
                new ArrayList<>(allocation.questions());

        Collections.shuffle(questions);

        if (previewAttempt) {
            questions =
                    new ArrayList<>(
                            previewCatalog.composeAttemptQuestions(
                                    questions,
                                    EXAM_QUESTION_COUNT,
                                    languageCode));
        }

        if (!allocation.defaultedWeightCategoryCodes().isEmpty()) {
            log.warn(
                    "Bank-eligible theory categories have no explicit exam weight; default weight {} is used: {}",
                    TheoryExamBlueprintPolicy.DEFAULT_CATEGORY_WEIGHT,
                    allocation.defaultedWeightCategoryCodes());
        }
        log.info("Selected {} questions for exam: bankEligible={}, userAvailable={}, blueprint={}, "
                        + "allocated={}, difficulties={}, relaxedDifficulty={}",
                questions.size(),
                allocation.bankEligibleCounts(),
                allocation.userAvailableCounts(),
                allocation.blueprintCategoryTargets(),
                allocation.categoryTargets(),
                allocation.difficultyCounts(),
                allocation.difficultyRelaxed());

        // AC6-AC7: Create exam simulation (UTC-aware timestamps)
        Instant now = Instant.now();
        Instant expiresAt = now.plus(Duration.ofSeconds(
                TheoryExamTiming.totalSeconds(questions.size())));

        ExamSimulation exam = new ExamSimulation();
        exam.setUserId(userId);
        exam.setStartedAt(now);
        exam.setExpiresAt(expiresAt);
        exam.setTotalQuestions(EXAM_QUESTION_COUNT);
        exam.setStatus(ExamSimulation.ExamStatus.IN_PROGRESS);
        exam.setLanguageCode(languageCode);

        exam = examRepository.save(exam);
        log.info("Created exam simulation: id={}, expiresAt={}", exam.getId(), expiresAt);

        // Link questions to exam
        List<ExamSimulationQuestion> examQuestionsList = new ArrayList<>();
        for (int i = 0; i < questions.size(); i++) {
            QuizQuestion question = questions.get(i);

            ExamSimulationQuestion esq = new ExamSimulationQuestion();
            esq.setExam(exam);
            esq.setQuestion(question); // ✅ Set the actual question object (fixes NPE!)
            esq.setQuestionId(question.getId());
            esq.setQuestionOrder(i + 1);
            questionSnapshotService.captureInto(esq, question);
            esq = examQuestionRepository.save(esq);
            examQuestionsList.add(esq);
        }

        // ✅ Force load lazy collections to prevent LazyInitializationException
        // This must be done inside @Transactional method
        examQuestionsList.forEach(esq -> {
            QuizQuestion q = esq.getQuestion();
            if (q != null && q.getOptions() != null) {
                q.getOptions().size(); // Trigger lazy loading
            }
        });

        log.info("✅ Exam simulation started successfully: examId={}, userId={}, questions={}",
                exam.getId(), userId, EXAM_QUESTION_COUNT);

        return exam; // Return entity, controller will map to DTO
    }

    @Transactional
    public ExamStartResponse startExamResponse(Long userId) {

        boolean fullAccess =
                examAccessService.hasFullAccess(userId);

        ExamSimulation exam =
                startExamSimulation(
                        userId,
                        !fullAccess);

        // Mark API-created attempts so the preview paywall lifecycle can pause
        // and resume them. Access checks also apply to legacy attempts loaded
        // from the database after entitlement expiry.
        if (!exam.isPreviewAttempt()) {
            exam.setPreviewAttempt(true);
            exam = examRepository.save(exam);
        }

        return toAccessAwareStartResponse(exam, userId);
    }

    /**
     * Get exam by ID.
     *
     * @param examId Exam ID
     * @return Exam simulation
     * @throws IllegalArgumentException if exam not found
     */
    @Transactional(readOnly = true)
    public ExamSimulation getExamById(Long examId) {
        return examRepository.findById(examId)
                .orElseThrow(() -> new IllegalArgumentException(messages.get("exam.not_found", examId)));
    }

    /**
     * Get exam questions in order.
     * ✅ Eagerly loads options to prevent LazyInitializationException
     *
     * @param examId Exam ID
     * @return List of questions in exam order with loaded options
     */
    @Transactional(readOnly = true)
    public List<ExamSimulationQuestion> getExamQuestions(Long examId) {
        List<ExamSimulationQuestion> examQuestions = examQuestionRepository.findByExamIdOrderByQuestionOrder(examId);

        // ✅ Force load lazy collections inside transaction
        examQuestions.forEach(esq -> {
            QuizQuestion q = esq.getQuestion();
            if (q != null && q.getOptions() != null) {
                q.getOptions().size(); // Trigger lazy loading
            }
        });

        return examQuestions;
    }

    /** The persisted question order fixes the preview size for this attempt. */
    private int freeQuestionLimit(ExamSimulation exam) {
        return freeQuestionLimit(getExamQuestions(exam.getId()));
    }

    private int freeQuestionLimit(List<ExamSimulationQuestion> questions) {
        Set<Long> seenCategories = new java.util.HashSet<>();
        for (ExamSimulationQuestion item : questions) {
            QuizQuestion question = item.getQuestion();
            if (question == null || question.getCategory() == null
                    || question.getCategory().getId() == null
                    || !seenCategories.add(question.getCategory().getId())) {
                break;
            }
        }
        return seenCategories.size();
    }

    /**
     * Check if user can start exam.
     *
     * @param userId User ID
     * @return true if user can start exam
     */
    @Transactional
    public boolean canStartExam(Long userId) {
        ExamSimulation exam = examRepository.findByUserIdAndStatus(userId, ExamSimulation.ExamStatus.IN_PROGRESS)
                .orElse(null);

        if (exam == null) {
            return true;
        }

        if (isPreviewPausedAtPaywall(exam)) {
            return false;
        }

        if (Instant.now().isAfter(exam.getExpiresAt())) {
            exam.setStatus(ExamSimulation.ExamStatus.EXPIRED);
            examRepository.save(exam);
            log.info("Auto-expired stale IN_PROGRESS exam {} during canStartExam for user {}",
                    exam.getId(), userId);
            return true;
        }

        return false;
    }

    /**
     * Get active exam for user.
     * ✅ Eagerly loads exam questions and options to prevent
     * LazyInitializationException
     *
     * @param userId User ID
     * @return Active exam or null
     */
    @Transactional
    public ExamSimulation getActiveExam(Long userId) {
        ExamSimulation exam = examRepository
                .findByUserIdAndStatus(
                        userId,
                        ExamSimulation.ExamStatus.IN_PROGRESS)
                .orElse(null);

        if (exam == null) {
            return null;
        }

        Instant now = Instant.now();

        if (examAccessService.hasFullAccess(userId)) {

            resumePreviewAfterPaymentIfNeeded(
                    exam,
                    now);
        }

        // While the learner is waiting at the paywall, expiresAt is frozen.
        // Checkout time must never expire the persisted IN_PROGRESS attempt.
        if (!isPreviewPausedAtPaywall(exam)
                && now.isAfter(exam.getExpiresAt())) {

            exam.setStatus(
                    ExamSimulation.ExamStatus.EXPIRED);

            examRepository.save(exam);

            log.info(
                    "Auto-expired stale IN_PROGRESS exam {} during getActiveExam for user {}",
                    exam.getId(),
                    userId);

            return null;
        }

        List<ExamSimulationQuestion> questions =
                examQuestionRepository
                        .findByExamIdOrderByQuestionOrder(
                                exam.getId());

        questions.forEach(esq -> {
            QuizQuestion question = esq.getQuestion();

            if (question != null
                    && question.getOptions() != null) {
                question.getOptions().size();
            }
        });

        return exam;
    }
    @Transactional
    public ExamStartResponse getActiveExamResponse(Long userId) {
        ExamSimulation activeExam = getActiveExam(userId);
        if (activeExam == null) {
            return null;
        }

        return toAccessAwareStartResponse(activeExam, userId);
    }

    /** Get learner-visible exam history. Only completed attempts have results. */
    @Transactional(readOnly = true)
    public List<ExamSimulation> getCompletedExams(Long userId) {
        log.info("Fetching exam history for user: {}", userId);
        return examRepository.findByUserIdAndStatusOrderByCompletedAtDesc(
                userId, ExamSimulation.ExamStatus.COMPLETED);
    }

    /** Get all learner attempts so the client can render lifecycle states. */
    @Transactional(readOnly = true)
    public List<ExamSimulation> getExamHistory(Long userId) {
        log.info("Fetching all exam attempts for user: {}", userId);
        return examRepository.findByUserIdOrderByStartedAtDesc(userId);
    }

    /**
     * Complete (submit) an exam simulation.
     *
     * Called when the user clicks "Submit Exam". Marks the exam as COMPLETED,
     * calculates and persists the final score on the exam entity.
     *
     * Idempotent: safe to call multiple times — subsequent calls on an already
     * COMPLETED exam resolve the existing result without repeating side effects.
     *
     * @param examId Exam ID
     * @param userId Authenticated user ID (ownership check)
     */
    @Transactional
    public void completeExam(Long examId, Long userId) {
        log.info("Completing exam: examId={}, userId={}", examId, userId);

        ExamSimulation exam = examRepository.findByIdForUpdate(examId)
                .orElseThrow(() -> new ExamNotFoundException(
                        messages.get("exam.not_found", examId)));

        if (!exam.getUserId().equals(userId)) {
            throw new UnauthorizedException(userId, examId);
        }

        // Idempotent — already in a terminal state, nothing to do
        if (exam.getStatus() == ExamSimulation.ExamStatus.COMPLETED) {
            log.info("Exam {} already completed; resolving the existing result", examId);
            return;
        }

        if (exam.getStatus() != ExamSimulation.ExamStatus.IN_PROGRESS) {
            throw new ExamNotActiveException(
                    messages.get("exam.complete.invalid_status", exam.getStatus()));
        }

        if (exam.isPreviewAttempt()
                && !examAccessService.hasFullAccess(userId)
                && answerRepository.countByExamId(examId)
                        >= freeQuestionLimit(exam)) {
            throw new FreeExamLimitReachedException(examId, null);
        }

        // Calculate final score from all submitted answers
        List<ExamSimulationAnswer> answers = answerRepository.findByExamId(examId);
        if (answers.size() != exam.getTotalQuestions()) {
            throw new ExamNotActiveException(messages.get(
                    "exam.complete.unanswered",
                    answers.size(),
                    exam.getTotalQuestions()));
        }
        int correctCount = (int) answers.stream()
                .filter(ExamSimulationAnswer::getIsCorrect)
                .count();
        int totalQuestions = exam.getTotalQuestions();
        double scorePercentage = (correctCount * 100.0) / totalQuestions;

        // Persist completion state and score on the exam entity
        Instant completedAt = Instant.now();
        exam.setStatus(ExamSimulation.ExamStatus.COMPLETED);
        exam.setCompletedAt(completedAt);
        exam.setCorrectAnswers(correctCount);
        exam.setScorePercentage(scorePercentage);
        exam.setTimeTakenSeconds(calculateElapsedSeconds(
                exam.getStartedAt(),
                completedAt,
                exam.getTotalQuestions(),
                exam.getPaywallPausedSeconds()));

        examRepository.save(exam);

        log.info("Exam completed: examId={}, score={}/{} ({}%)",
                examId, correctCount, totalQuestions,
                String.format("%.1f", scorePercentage));

        // ── Story N1: Fire exam-result notification ──────────────────────────
        boolean passed = correctCount >= PASSING_SCORE;
        try {
            if (passed) {
                notificationService.createExamPassedNotification(
                        exam.getUserId(), examId, correctCount, totalQuestions);
            } else {
                int pointsShort = PASSING_SCORE - correctCount;
                notificationService.createExamFailedNotification(
                        exam.getUserId(), examId, correctCount, totalQuestions, pointsShort);
            }
        } catch (Exception ex) {
            // Notification failure must NEVER roll back the exam completion
            log.warn("Failed to create exam notification for examId={}: {}", examId, ex.getMessage());
        }


        // ── Story N3: Fire ACHIEVEMENT notifications ──────────────────────────
        try {
            achievementService.checkAndAwardExamAchievements(exam.getUserId(), examId, passed, correctCount);
        } catch (Exception ex) {
            log.warn("Failed to check achievements for examId={}: {}", examId, ex.getMessage());
        }

        // ── Dashboard: Update user_category_progress from exam answers ────────
        // Each answered exam question now counts towards the user's category progress
        // so the dashboard reflects exam activity (not just practice sessions).
        try {
            LocalDateTime now_ldt = LocalDateTime.now();
            Map<Long, UserCategoryProgress> updatedProgress = new HashMap<>();
            Map<Long, TheoryExamQuestionSnapshot> snapshots = loadExamSnapshots(examId);
            Map<Long, Category> currentCategories = loadCurrentCategoriesById();

            for (ExamSimulationAnswer answer : answers) {
                if (answer.isTimedOut())
                    continue;

                QuizQuestion q = answer.getQuestion();
                if (q == null)
                    continue;

                ExamCategory examCategory = resolveExamCategory(
                        q,
                        snapshots.get(q.getId()),
                        currentCategories);

                if (examCategory == null)
                    continue;

                UserCategoryProgress progress = progressRepository
                        .findByUserIdAndCategoryId(userId, examCategory.id())
                        .orElseGet(() -> {
                            UserCategoryProgress np = new UserCategoryProgress();
                            np.setUserId(userId);
                            np.setCategoryId(examCategory.id());
                            if (examCategory.currentEntity() != null) {
                                np.setCategory(examCategory.currentEntity());
                            }
                            np.setQuestionsAttempted(0);
                            np.setCorrectAnswers(0);
                            np.setMasteryLevel(UserCategoryProgress.MasteryLevel.BEGINNER);
                            return np;
                        });

                progress.setQuestionsAttempted(progress.getQuestionsAttempted() + 1);

                if (Boolean.TRUE.equals(answer.getIsCorrect())) {
                    progress.setCorrectAnswers(progress.getCorrectAnswers() + 1);
                }

                progress.setLastPracticed(now_ldt);
                progress.updateAccuracy();
                progressRepository.save(progress);
                updatedProgress.put(examCategory.id(), progress);
            }

            // Evaluate cumulative evidence only after every answered question is recorded.
            var categoryMap = calculateCategoryBreakdown(examId, answers);
            boolean recentlyNotified = !notificationRepository.findByUserIdAndTypeAndCreatedAtAfter(
                    userId, NotificationType.WEAK_AREA, Instant.now().minusSeconds(24 * 3600)).isEmpty();
            if (!recentlyNotified) {
                for (Long categoryId : categoryMap.keySet().stream().sorted().toList()) {
                    var progress = updatedProgress.get(categoryId);
                    if (progress != null && WeakAreaNotificationPolicy.isWeak(
                            progress.getQuestionsAttempted(), progress.getCorrectAnswers())) {
                        var category = categoryMap.get(categoryId);
                        notificationService.createWeakAreaNotification(userId, category.getCategoryNameEn(),
                                category.getCategoryNameAr(), category.getCategoryNameNl(), category.getCategoryNameFr());
                        break;
                    }
                }
            }
            log.info("Dashboard progress updated from exam {}: {} answers processed for userId={}",
                    examId, answers.size(), userId);
        } catch (Exception ex) {
            // Progress update failure must NEVER roll back the exam completion
            log.warn("Failed to update dashboard progress from exam {}: {}", examId, ex.getMessage());
        }

        // ── History: Record exam answers in user_question_history ─────────────
        // Required for study streak calculation and question-history freshness
        // tracking.
        try {
            LocalDateTime now_ldt2 = LocalDateTime.now();
            for (ExamSimulationAnswer answer : answers) {
                if (answer.isTimedOut())
                    continue;
                QuizQuestion q = answer.getQuestion();
                if (q == null)
                    continue;
                historyRepository.upsertQuestionAnswered(
                        userId,
                        q.getId(),
                        now_ldt2,
                        Boolean.TRUE.equals(answer.getIsCorrect()),
                        0);
            }
            log.info("Question history updated from exam {}: {} records for userId={}",
                    examId, answers.size(), userId);
        } catch (Exception ex) {
            log.warn("Failed to update question history from exam {}: {}", examId, ex.getMessage());
        }

        // ── Streak: Count exam completion as a study day ───────────────────────
        try {
            streakService.updateStreakAndNotify(userId);
        } catch (Exception ex) {
            log.warn("Failed to update streak after exam {}: {}", examId, ex.getMessage());
        }
    }

    /**
     * Cancel an active exam.
     *
     * @param examId Exam ID
     */
    @Transactional
    public void cancelExam(Long examId, Long userId) {
        log.info("Cancelling exam: examId={}, userId={}", examId, userId);

        ExamSimulation exam = examRepository.findByIdForUpdate(examId)
                .orElseThrow(() -> new ExamNotFoundException(messages.get("exam.not_found", examId)));

        if (!exam.getUserId().equals(userId)) {
            throw new UnauthorizedException(userId, examId);
        }

        if (exam.getStatus() == ExamSimulation.ExamStatus.ABANDONED) {
            return;
        }

        if (exam.getStatus() != ExamSimulation.ExamStatus.IN_PROGRESS) {
            log.warn("Cannot cancel exam that is not in progress: examId={}, status={}",
                    examId, exam.getStatus());
            throw new ExamNotActiveException(messages.get("exam.cancel.not_active"));
        }

        // Mark as abandoned — distinct from a completed (submitted) exam
        exam.setStatus(ExamSimulation.ExamStatus.ABANDONED);
        exam.setCompletedAt(null);
        exam.setCorrectAnswers(null);
        exam.setScorePercentage(null);
        exam.setTimeTakenSeconds(null);

        examRepository.save(exam);

        log.info("✅ Exam cancelled: examId={}", examId);
    }

    /**
     * Records that one question was actually rendered to the exam owner.
     * Repeated requests for the same persisted exam question are idempotent.
     */
    // The paywall pause saved by enforceQuestionAccess must survive the rejection.
    @Transactional(noRollbackFor = {ExamExpiredException.class, FreeExamLimitReachedException.class})
    public void recordQuestionPresented(Long examId, Long questionId, Long userId) {
        ExamSimulation exam = examRepository.findById(examId)
                .orElseThrow(() -> new ExamNotFoundException(
                        messages.get("exam.not_found", examId)));

        if (!exam.getUserId().equals(userId)) {
            throw new UnauthorizedException(userId, examId);
        }
        if (exam.getStatus() != ExamSimulation.ExamStatus.IN_PROGRESS) {
            throw new ExamNotActiveException(
                    messages.get("exam.submit.invalid_status", exam.getStatus()));
        }

        ExamSimulationQuestion examQuestion =
                examQuestionRepository.findByExamIdAndQuestionId(examId, questionId)
                        .orElseThrow(() -> new QuestionNotFoundException(
                                messages.get(
                                        "exam.submit.question_not_found_in_exam",
                                        questionId,
                                        examId)));

        Instant accessNow = Instant.now();

        enforceQuestionAccess(
                exam,
                userId,
                examQuestion,
                accessNow);

        if (accessNow.isAfter(exam.getExpiresAt())) {
            exam.setStatus(ExamSimulation.ExamStatus.EXPIRED);
            examRepository.save(exam);
            throw new ExamExpiredException(
                    messages.get("exam.submit.expired", TheoryExamTiming.QUESTION_TIME_SECONDS),
                    examId);
        }

        persistPresentationIfAbsent(examId, questionId, userId, LocalDateTime.now());
    }

    /**
     * Submit answer for an exam question.
     * Story A2: Submit Exam Answer
     *
     * Features:
     * - Validates exam is IN_PROGRESS
     * - Validates question belongs to exam
     * - Validates selected option exists
     * - Records answer with timestamp
     * - Updates existing answer if already answered
     * - Does NOT reveal correctness (security)
     *
     * @param examId     Exam simulation ID
     * @param questionId Question ID
     * @param request    Answer submission request
     * @return Answer submission response
     * @throws ExamNotFoundException     if exam not found
     * @throws ExamNotActiveException    if exam not in progress
     * @throws QuestionNotFoundException if question not found in exam
     * @throws InvalidAnswerException    if selected option invalid
     */
    // The paywall pause saved by enforceQuestionAccess must survive the rejection.
    @Transactional(noRollbackFor = {ExamExpiredException.class, FreeExamLimitReachedException.class})
    public SubmitExamAnswerResponse submitAnswer(
            Long examId,
            Long questionId,
            SubmitExamAnswerRequest request,
            Long userId) {

        log.info("Submitting answer for exam {} question {} — user {}", examId, questionId, userId);

        // Story A4: Check time limit first (UTC-aware)
        Instant now = Instant.now();

        // 1. Validate exam exists and ownership
        ExamSimulation exam = examRepository.findByIdForUpdate(examId)
                .orElseThrow(() -> new ExamNotFoundException(
                        messages.get("exam.not_found", examId)));
        if (!exam.getUserId().equals(userId)) {
            throw new UnauthorizedException(userId, examId);
        }
        if (exam.getStatus() != ExamSimulation.ExamStatus.IN_PROGRESS) {
            throw new ExamNotActiveException(
                    messages.get("exam.submit.invalid_status", exam.getStatus()));
        }

        // Story A4: Preserve expiry precedence before question validation.
        // A genuine paywall pause is exempt because checkout time is frozen.
        if (!isPreviewPausedAtPaywall(exam)
                && now.isAfter(exam.getExpiresAt())) {
            exam.setStatus(ExamSimulation.ExamStatus.EXPIRED);
            examRepository.save(exam);
            log.warn("Exam {} expired at {}. Current time: {}", examId, exam.getExpiresAt(), now);
            throw new ExamExpiredException(
                    messages.get("exam.submit.expired", TheoryExamTiming.QUESTION_TIME_SECONDS),
                    examId);
        }

        // 2. Validate question belongs to this exam and enforce current access.
        ExamSimulationQuestion examQuestion =
                examQuestionRepository
                        .findByExamIdAndQuestionId(examId, questionId)
                        .orElseThrow(() -> new QuestionNotFoundException(
                                messages.get(
                                        "exam.submit.question_not_found_in_exam",
                                        questionId,
                                        examId)));

        boolean fullAccess =
                enforceQuestionAccess(
                        exam,
                        userId,
                        examQuestion,
                        now);

        // A submitted answer proves the question was presented. This is a fallback for
        // a failed client-side exposure request and remains idempotent per exam question.
        persistPresentationIfAbsent(examId, questionId, userId, LocalDateTime.now());

        // Load the actual question entity
        QuizQuestion question = questionRepository.findById(questionId)
                .orElseThrow(() -> new QuestionNotFoundException(
                        messages.get("exam.submit.question_not_found", questionId)));

        // 3. Validate selected option exists and belongs to question
        QuizAnswerOption selectedOption = optionRepository
                .findById(request.getSelectedOptionId())
                .orElseThrow(() -> new InvalidAnswerException(
                        messages.get("exam.submit.invalid_option", request.getSelectedOptionId())));

        boolean deliverableOption = question.getDeliverableOptions().stream()
                .anyMatch(option -> option.getId().equals(selectedOption.getId()));
        if (!selectedOption.getQuestion().getId().equals(questionId) || !deliverableOption) {
            throw new InvalidAnswerException(
                    messages.get("exam.submit.option_mismatch"));
        }
        QuizAnswerOption correctOption = question.getDeliverableOptions().stream()
                .filter(QuizAnswerOption::getIsCorrect)
                .findFirst()
                .orElseThrow(() -> new InvalidAnswerException(
                        messages.get("exam.submit.option_mismatch")));

        // 4. Check if answer already exists (update if exists, create if not)
        ExamSimulationAnswer answer = answerRepository
                .findByExamIdAndQuestionId(examId, questionId)
                .orElse(null);

        if (answer != null && answer.isTimedOut()) {
            throw new ExamNotActiveException(
                    messages.get("exam.submit.question_timed_out"));
        }

        if (answer == null) {
            // Create new answer
            answer = ExamSimulationAnswer.builder()
                    .exam(exam)
                    .question(question) // Use the loaded question entity
                    .selectedOption(selectedOption)
                    .correctOption(correctOption)
                    .isCorrect(selectedOption.getIsCorrect()) // Store but don't reveal
                    .answeredAt(now)
                    .answerState(AnswerState.ANSWERED)
                    .timeTakenSeconds(request.getTimeTakenSeconds() != null
                            ? request.getTimeTakenSeconds()
                            : 0)
                    .build();
            log.info("Created new answer for exam {} question {}", examId, questionId);
        } else {
            // Update existing answer
            answer.setQuestion(question); // Ensure question is set
            answer.setSelectedOption(selectedOption);
            answer.setCorrectOption(correctOption);
            answer.setIsCorrect(selectedOption.getIsCorrect());
            answer.setAnsweredAt(now);
            answer.setAnswerState(AnswerState.ANSWERED);
            answer.setTimedOutAt(null);
            if (request.getTimeTakenSeconds() != null) {
                answer.setTimeTakenSeconds(request.getTimeTakenSeconds());
            }
            log.info("Updated existing answer for exam {} question {}", examId, questionId);
        }

        answer = answerRepository.save(answer);

        // 5. Get progress statistics
        long totalAnswered =
                answerRepository.countByExamId(examId);

        markPaywallReachedIfNeeded(
                exam,
                fullAccess,
                totalAnswered,
                now);

        ExamAccessState answerAccessState;
        if (fullAccess) {
            answerAccessState = ExamAccessState.FULL_ACTIVE;
        } else if (totalAnswered >= freeQuestionLimit(exam)) {
            answerAccessState = ExamAccessState.FREE_LIMIT_REACHED;
        } else {
            answerAccessState = ExamAccessState.PREVIEW_ACTIVE;
        }

        SubmitExamAnswerResponse.SubmitExamAnswerResponseBuilder responseBuilder =
                SubmitExamAnswerResponse.builder()
                        .answerId(answer.getId())
                        .examId(examId)
                        .questionId(questionId)
                        .selectedOptionId(request.getSelectedOptionId())
                        .submittedAt(answer.getAnsweredAt())
                        .message(messages.get("exam.submit.success"))
                        .totalAnswered((int) totalAnswered)
                        .totalQuestions(EXAM_QUESTION_COUNT)
                        .accessState(answerAccessState);

        // Full paid exams remain blind during the exam.
        // Correctness is exposed only inside the free preview.
        if (!fullAccess) {
            responseBuilder
                    .correct(answer.getIsCorrect())
                    .correctOptionId(correctOption.getId());
        }

        SubmitExamAnswerResponse response = responseBuilder.build();

        log.info("Answer submitted successfully. Progress: {}/{}", totalAnswered, EXAM_QUESTION_COUNT);

        return response;
    }

    /**
     * Finalizes one displayed theory question as unanswered after its 15-second
     * timer expires. Repeated timeout requests and a timeout racing an already
     * persisted answer are harmless.
     */
    // The paywall pause saved by enforceQuestionAccess must survive the rejection.
    @Transactional(noRollbackFor = {ExamExpiredException.class, FreeExamLimitReachedException.class})
    public void recordQuestionTimeout(Long examId, Long questionId, Long userId) {
        Instant timedOutAt = Instant.now();
        ExamSimulation exam = examRepository.findByIdForUpdate(examId)
                .orElseThrow(() -> new ExamNotFoundException(
                        messages.get("exam.not_found", examId)));

        if (!exam.getUserId().equals(userId)) {
            throw new UnauthorizedException(userId, examId);
        }
        if (exam.getStatus() != ExamSimulation.ExamStatus.IN_PROGRESS) {
            throw new ExamNotActiveException(
                    messages.get("exam.submit.invalid_status", exam.getStatus()));
        }

        ExamSimulationQuestion examQuestion =
                examQuestionRepository.findByExamIdAndQuestionId(examId, questionId)
                        .orElseThrow(() -> new QuestionNotFoundException(
                                messages.get(
                                        "exam.submit.question_not_found_in_exam",
                                        questionId,
                                        examId)));

        boolean fullAccess =
                enforceQuestionAccess(
                        exam,
                        userId,
                        examQuestion,
                        timedOutAt);

        if (timedOutAt.isAfter(exam.getExpiresAt())) {
            exam.setStatus(ExamSimulation.ExamStatus.EXPIRED);
            examRepository.save(exam);
            throw new ExamExpiredException(
                    messages.get("exam.submit.expired", TheoryExamTiming.QUESTION_TIME_SECONDS),
                    examId);
        }

        persistPresentationIfAbsent(examId, questionId, userId, LocalDateTime.now());

        ExamSimulationAnswer existing = answerRepository
                .findByExamIdAndQuestionId(examId, questionId)
                .orElse(null);
        if (existing != null) {
            return;
        }

        QuizQuestion question = questionRepository.findById(questionId)
                .orElseThrow(() -> new QuestionNotFoundException(
                        messages.get("exam.submit.question_not_found", questionId)));
        QuizAnswerOption correctOption = question.getDeliverableOptions().stream()
                .filter(QuizAnswerOption::getIsCorrect)
                .findFirst()
                .orElseThrow(() -> new InvalidAnswerException(
                        messages.get("exam.submit.option_mismatch")));

        answerRepository.save(ExamSimulationAnswer.builder()
                .exam(exam)
                .question(question)
                .selectedOption(null)
                .correctOption(correctOption)
                .isCorrect(false)
                .timeTakenSeconds(15)
                .answeredAt(timedOutAt)
                .answerState(AnswerState.TIMED_OUT)
                .timedOutAt(timedOutAt)
                .build());

        long totalFinalized =
                answerRepository.countByExamId(examId);

        markPaywallReachedIfNeeded(
                exam,
                fullAccess,
                totalFinalized,
                timedOutAt);
    }

    private ExamStartResponse toAccessAwareStartResponse(
            ExamSimulation exam,
            Long userId) {

        boolean fullAccess = examAccessService.hasFullAccess(userId);

        List<ExamSimulationQuestion> allQuestions =
                getExamQuestions(exam.getId());
        int previewLimit = freeQuestionLimit(allQuestions);

        List<ExamSimulationAnswer> finalizedAnswers =
                answerRepository.findByExamId(exam.getId());

        Set<Long> finalizedIds = finalizedAnswers.stream()
                .map(ExamSimulationAnswer::getQuestion)
                .filter(java.util.Objects::nonNull)
                .map(QuizQuestion::getId)
                .collect(Collectors.toSet());

        List<ExamSimulationQuestion> visibleQuestions =
                fullAccess
                        ? allQuestions
                        : allQuestions.stream()
                                .filter(question ->
                                        question.getQuestionOrder()
                                                <= previewLimit)
                                .toList();

        List<Long> visibleFinalizedIds = visibleQuestions.stream()
                .filter(question ->
                        finalizedIds.contains(question.getQuestionId()))
                .map(ExamSimulationQuestion::getQuestionId)
                .toList();

        int finalizedPreviewCount =
                (int) allQuestions.stream()
                        .filter(question ->
                                question.getQuestionOrder()
                                        <= previewLimit)
                        .filter(question ->
                                finalizedIds.contains(question.getQuestionId()))
                        .count();

        markPaywallReachedIfNeeded(
                exam,
                fullAccess,
                finalizedPreviewCount,
                Instant.now());

        ExamAccessMode accessMode =
                fullAccess
                        ? ExamAccessMode.FULL
                        : ExamAccessMode.PREVIEW;

        ExamAccessState accessState;

        if (fullAccess) {
            accessState = ExamAccessState.FULL_ACTIVE;
        } else if (finalizedPreviewCount
                >= previewLimit) {
            accessState = ExamAccessState.FREE_LIMIT_REACHED;
        } else {
            accessState = ExamAccessState.PREVIEW_ACTIVE;
        }

        int resumeQuestionOrder;

        if (!fullAccess
                && accessState == ExamAccessState.FREE_LIMIT_REACHED) {

            resumeQuestionOrder =
                    previewLimit + 1;

        } else {

            resumeQuestionOrder =
                    allQuestions.stream()
                            .filter(question ->
                                    fullAccess
                                            || question.getQuestionOrder()
                                                    <= previewLimit)
                            .filter(question ->
                                    !finalizedIds.contains(question.getQuestionId()))
                            .map(ExamSimulationQuestion::getQuestionOrder)
                            .findFirst()
                            .orElse(exam.getTotalQuestions());
        }

        ExamStartResponse response =
                examMapper.toStartResponse(
                        exam,
                        visibleQuestions);

        response.setAccessMode(accessMode);
        response.setAccessState(accessState);
        response.setFreeQuestionLimit(
                previewLimit);
        response.setResumeQuestionOrder(resumeQuestionOrder);
        response.setFinalizedQuestionIds(visibleFinalizedIds);

        response.setServerTime(Instant.now());
        // presented_at is persisted using the server's local timezone. Reuse
        // that first presentation; a reload must never grant another 15 seconds.
        if (accessState != ExamAccessState.FREE_LIMIT_REACHED) {
            allQuestions.stream()
                    .filter(question -> question.getQuestionOrder() == resumeQuestionOrder)
                    .filter(question -> !finalizedIds.contains(question.getQuestionId()))
                    .map(ExamSimulationQuestion::getPresentedAt)
                    .filter(java.util.Objects::nonNull)
                    .findFirst()
                    .ifPresent(presentedAt -> {
                        Instant deadline = presentedAt.atZone(java.time.ZoneId.systemDefault())
                                .toInstant().plusSeconds(TheoryExamTiming.QUESTION_TIME_SECONDS);
                        response.setQuestionDeadlineAt(deadline.isAfter(exam.getExpiresAt())
                                ? exam.getExpiresAt() : deadline);
                    });
        }

        return response;
    }

    /**
     * Enforces server-side theory-exam access.
     *
     * Every active attempt continuously respects the current entitlement state.
     */
    private boolean enforceQuestionAccess(
            ExamSimulation exam,
            Long userId,
            ExamSimulationQuestion examQuestion,
            Instant now) {

        // A running attempt that already exhausted its active exam window
        // cannot be revived by entering another paywall cycle.
        // A genuinely paused attempt is exempt because its clock is frozen.
        if (!isPreviewPausedAtPaywall(exam)
                && now.isAfter(exam.getExpiresAt())) {

            exam.setStatus(
                    ExamSimulation.ExamStatus.EXPIRED);

            examRepository.save(exam);

            throw new ExamExpiredException(
                    messages.get(
                            "exam.submit.expired",
                            TheoryExamTiming.QUESTION_TIME_SECONDS),
                    exam.getId());
        }

        boolean fullAccess =
                examAccessService.hasFullAccess(userId);

        if (fullAccess) {
            resumePreviewAfterPaymentIfNeeded(
                    exam,
                    now);

            return true;
        }

        if (isPreviewPausedAtPaywall(exam)) {
            throw new FreeExamLimitReachedException(
                    exam.getId(),
                    examQuestion.getQuestionId());
        }

        if (examQuestion.getQuestionOrder()
                > freeQuestionLimit(exam)) {

            long finalizedCount =
                    answerRepository.countByExamId(
                            exam.getId());

            markPaywallReachedIfNeeded(
                    exam,
                    false,
                    finalizedCount,
                    now);

            throw new FreeExamLimitReachedException(
                    exam.getId(),
                    examQuestion.getQuestionId());
        }

        return false;
    }

    /**
     * Records the moment access stops after the free section.
     * Reaching the paywall never changes ExamStatus.
     */
    private void markPaywallReachedIfNeeded(
            ExamSimulation exam,
            boolean fullAccess,
            long finalizedCount,
            Instant now) {

        if (fullAccess
                || finalizedCount
                        < freeQuestionLimit(exam)) {
            return;
        }

        if (isPreviewPausedAtPaywall(exam)) {
            return;
        }

        // Also supports entitlement expiry during an already-started exam.
        // Never increase the active-time budget when entering a new
        // paywall cycle.
        Instant persistedNow =
                now.truncatedTo(
                        java.time.temporal.ChronoUnit.MICROS);

        int remainingQuestions =
                Math.max(
                        0,
                        exam.getTotalQuestions()
                                - (int) Math.min(
                                        finalizedCount,
                                        exam.getTotalQuestions()));

        int questionBoundSeconds =
                TheoryExamTiming.totalSeconds(
                        remainingQuestions);

        Instant questionBoundDeadline =
                persistedNow.plusSeconds(
                        questionBoundSeconds);

        if (exam.getExpiresAt().isAfter(questionBoundDeadline)) {
            exam.setExpiresAt(questionBoundDeadline);
        }

        exam.setPaywallReachedAt(persistedNow);
        exam.setFullAccessResumedAt(null);

        examRepository.save(exam);

        log.info(
                "Theory exam {} paused at paywall after {} finalized questions",
                exam.getId(),
                finalizedCount);
    }

    /**
     * Restarts only the remaining answering window after payment.
     *
     * The remaining time follows the number of questions left after the
     * category preview, at 15 seconds per question.
     *
     * Idempotent: once fullAccessResumedAt is set, refreshes do not
     * grant additional time.
     */
    private void resumePreviewAfterPaymentIfNeeded(
            ExamSimulation exam,
            Instant now) {

        if (!isPreviewPausedAtPaywall(exam)) {
            return;
        }

        Instant paywallReachedAt =
                exam.getPaywallReachedAt();

        // PostgreSQL TIMESTAMPTZ persists microsecond precision.
        Instant persistedNow =
                now.truncatedTo(
                        java.time.temporal.ChronoUnit.MICROS);

        long currentPauseSeconds =
                Math.max(
                        0L,
                        Duration.between(
                                paywallReachedAt,
                                persistedNow)
                                .getSeconds());

        long accumulatedPauseSeconds =
                Math.max(
                        0L,
                        exam.getPaywallPausedSeconds())
                        + currentPauseSeconds;

        // Shift the already-frozen deadline instead of rebuilding it.
        // This preserves exactly the active time that remained before
        // checkout and prevents repeated purchases from inflating time.
        exam.setExpiresAt(
                exam.getExpiresAt()
                        .plusSeconds(currentPauseSeconds));

        exam.setPaywallPausedSeconds(
                accumulatedPauseSeconds);

        exam.setFullAccessResumedAt(
                persistedNow);

        examRepository.save(exam);

        log.info(
                "Theory exam {} resumed after {} paywall seconds; accumulated pause={} seconds",
                exam.getId(),
                currentPauseSeconds,
                accumulatedPauseSeconds);
    }

    private boolean isPreviewPausedAtPaywall(
            ExamSimulation exam) {

        return exam != null
                && exam.getPaywallReachedAt() != null
                && exam.getFullAccessResumedAt() == null;
    }

    private void persistPresentationIfAbsent(
            Long examId,
            Long questionId,
            Long userId,
            LocalDateTime presentedAt) {
        int updated = examQuestionRepository.markPresentedIfAbsent(examId, questionId, presentedAt);
        if (updated == 1) {
            historyRepository.upsertQuestionPresented(
                    userId,
                    questionId,
                    presentedAt,
                    HISTORY_CONTEXT_EXAM);
        }
    }

    /**
     * Get exam results with detailed breakdown.
     * Story A3: View Exam Results (Production Ready v2.0)
     *
     * @param examId Exam ID
     * @param userId User ID (for ownership verification)
     * @return Comprehensive exam results with recommendations
     * @throws ExamNotFoundException     if exam not found
     * @throws ExamNotCompletedException if exam not completed
     * @throws UnauthorizedException     if user doesn't own the exam
     */
    // The auto-expire save must survive the ExamNotCompletedException below.
    @Transactional(noRollbackFor = ExamNotCompletedException.class)
    public ExamResultsDTO getExamResults(Long examId, Long userId) {
        log.info("Fetching exam results: examId={}, userId={}", examId, userId);

        // 1. Load exam and verify ownership
        ExamSimulation exam = examRepository.findById(examId)
                .orElseThrow(() -> new ExamNotFoundException(
                        messages.get("exam.not_found", examId)));

        if (!exam.getUserId().equals(userId)) {
            throw new UnauthorizedException(userId, examId);
        }

        // ✅ Auto-expire if time has passed (Story A4)
        if (exam.getStatus() == ExamSimulation.ExamStatus.IN_PROGRESS &&
                Instant.now().isAfter(exam.getExpiresAt())) {
            exam.setStatus(ExamSimulation.ExamStatus.EXPIRED);
            examRepository.saveAndFlush(exam); // Save immediately
            log.info("Auto-expired exam {} after time limit", examId);
        }

        // Only canonical COMPLETED attempts expose completed-result analytics.
        if (exam.getStatus() != ExamSimulation.ExamStatus.COMPLETED) {
            throw new ExamNotCompletedException(examId, exam.getStatus().name());
        }

        // 3. Load all answers
        List<ExamSimulationAnswer> answers = answerRepository.findByExamId(examId);
        log.debug("Loaded {} answers for exam {}", answers.size(), examId);

        // 4. Calculate category breakdown (with performance levels)
        Map<Long, CategoryBreakdownDTO> categoryMap = calculateCategoryBreakdown(examId, answers);
        List<CategoryBreakdownDTO> categoryBreakdown = new ArrayList<>(categoryMap.values());

        // Sort by accuracy (worst first) to highlight weak areas
        categoryBreakdown.sort(Comparator.comparing(CategoryBreakdownDTO::getAccuracyPercentage));

        // 5. Get incorrect questions (with enhanced details)
        List<IncorrectQuestionDTO> incorrectQuestions = getIncorrectQuestions(examId, answers);

        // 5b. Get all answered questions for full review
        List<AllAnsweredQuestionDTO> allAnswers = getAllAnswers(examId, answers);

        // 6. Calculate statistics
        int totalQuestions = exam.getTotalQuestions();
        int answeredCount = (int) answers.stream().filter(answer -> !answer.isTimedOut()).count();
        int correctCount = (int) answers.stream().filter(ExamSimulationAnswer::getIsCorrect).count();
        int wrongCount = answeredCount - correctCount;
        int unansweredCount = totalQuestions - answeredCount;

        double scorePercentage = (correctCount * 100.0) / totalQuestions;
        boolean passed = correctCount >= PASSING_SCORE;

        String resultStatus = passed ? "PASSED" : "FAILED";
        int pointsToPass = passed ? 0 : (PASSING_SCORE - correctCount);

        Integer totalTime = resolveExamElapsedSeconds(exam);
        Integer avgTime = totalTime != null && answeredCount > 0
                ? totalTime / answeredCount
                : null;

        // Calculate duration in minutes
        Integer durationMinutes = totalTime != null ? totalTime / 60 : null;

        // 7. Identify weak categories (<60% accuracy)
        List<String> weakCategories = categoryBreakdown.stream()
                .filter(cat -> cat.getIsWeakArea() != null && cat.getIsWeakArea())
                .map(CategoryBreakdownDTO::getCategoryNameEn)
                .collect(Collectors.toList());

        // 8. Generate personalized recommendation
        String recommendedAction = generateRecommendation(passed, weakCategories, scorePercentage, pointsToPass);

        // 9. Build comprehensive DTO
        ExamResultsDTO results = ExamResultsDTO.builder()
                .examId(examId)
                .userId(userId)
                .completedAt(exam.getCompletedAt())
                .totalQuestions(totalQuestions)
                .correctAnswers(correctCount)
                .wrongAnswers(wrongCount)
                .scorePercentage(Math.round(scorePercentage * 100.0) / 100.0) // 2 decimals
                .passed(passed)
                .passingScore(PASSING_SCORE)
                .timeTakenSeconds(totalTime)
                .averageTimePerQuestion(avgTime)
                // Production enhancements (v2.0)
                .durationMinutes(durationMinutes)
                .answeredCount(answeredCount)
                .unansweredCount(unansweredCount)
                .resultStatus(resultStatus)
                .passingThreshold(PASSING_SCORE)
                .pointsToPass(pointsToPass)
                .weakCategories(weakCategories)
                .recommendedAction(recommendedAction)
                // Breakdowns
                .categoryBreakdown(categoryBreakdown)
                .incorrectQuestions(incorrectQuestions)
                .allAnswers(allAnswers)
                .build();

        log.info("✅ Exam results calculated: examId={}, score={}/{} ({}%), passed={}",
                examId, correctCount, totalQuestions, scorePercentage, passed);

        return results;
    }

    /**
     * Calculate performance breakdown by category (Production v2.0).
     * Includes performance levels and weak area detection.
     */
    private Map<Long, CategoryBreakdownDTO> calculateCategoryBreakdown(
            Long examId,
            List<ExamSimulationAnswer> answers) {

        Map<Long, CategoryBreakdownDTO> categoryMap = new HashMap<>();
        Map<Long, TheoryExamQuestionSnapshot> snapshots = loadExamSnapshots(examId);
        Map<Long, Category> currentCategories = loadCurrentCategoriesById();

        for (ExamSimulationAnswer answer : answers) {
            if (answer.isTimedOut()) {
                continue;
            }

            QuizQuestion question = answer.getQuestion();
            if (question == null) {
                continue;
            }

            ExamCategory category = resolveExamCategory(
                    question,
                    snapshots.get(question.getId()),
                    currentCategories);

            if (category == null) {
                continue;
            }

            CategoryBreakdownDTO breakdown = categoryMap.computeIfAbsent(
                    category.id(),
                    id -> CategoryBreakdownDTO.builder()
                            .categoryId(id)
                            .categoryCode(category.code())
                            .categoryNameEn(category.nameEn())
                            .categoryNameAr(category.nameAr())
                            .categoryNameNl(category.nameNl())
                            .categoryNameFr(category.nameFr())
                            .totalQuestions(0)
                            .correctAnswers(0)
                            .wrongAnswers(0)
                            .accuracyPercentage(0.0)
                            .build());

            breakdown.setTotalQuestions(breakdown.getTotalQuestions() + 1);

            if (Boolean.TRUE.equals(answer.getIsCorrect())) {
                breakdown.setCorrectAnswers(breakdown.getCorrectAnswers() + 1);
            } else {
                breakdown.setWrongAnswers(breakdown.getWrongAnswers() + 1);
            }
        }

        categoryMap.values().forEach(breakdown -> {
            if (breakdown.getTotalQuestions() > 0) {
                double accuracy =
                        (breakdown.getCorrectAnswers() * 100.0)
                                / breakdown.getTotalQuestions();

                breakdown.setAccuracyPercentage(
                        Math.round(accuracy * 100.0) / 100.0);

                breakdown.setPerformanceLevel(
                        calculatePerformanceLevel(accuracy));

                breakdown.setIsWeakArea(
                        accuracy < 60.0);
            }
        });

        return categoryMap;
    }

    /**
     * Get details of incorrectly answered questions (Production v2.0).
     * Enhanced with analytics fields and error categorization.
     */
    private List<IncorrectQuestionDTO> getIncorrectQuestions(
            Long examId,
            List<ExamSimulationAnswer> answers) {

        Map<Long, TheoryExamQuestionSnapshot> snapshots = loadExamSnapshots(examId);
        Map<Long, Category> currentCategories = loadCurrentCategoriesById();

        return answers.stream()
                .filter(answer -> !answer.isTimedOut() && !answer.getIsCorrect())
                .map(answer -> {
                    QuizQuestion question = answer.getQuestion();
                    QuizAnswerOption selectedOption = answer.getSelectedOption();

                    if (question == null || selectedOption == null) {
                        return null;
                    }

                    QuizAnswerOption correctOption =
                            resolveHistoricalCorrectOption(answer, question);

                    if (correctOption == null) {
                        return null;
                    }

                    ExamCategory category = resolveExamCategory(
                            question,
                            snapshots.get(question.getId()),
                            currentCategories);

                    String selectedEn =
                            roadSignReferenceTextResolver.resolveEn(
                                    selectedOption.getOptionTextEn());
                    String selectedAr =
                            roadSignReferenceTextResolver.resolveAr(
                                    selectedOption.getOptionTextAr());
                    String selectedNl =
                            roadSignReferenceTextResolver.resolveNl(
                                    selectedOption.getOptionTextNl());
                    String selectedFr =
                            roadSignReferenceTextResolver.resolveFr(
                                    selectedOption.getOptionTextFr());

                    String correctEn =
                            roadSignReferenceTextResolver.resolveEn(
                                    correctOption.getOptionTextEn());
                    String correctAr =
                            roadSignReferenceTextResolver.resolveAr(
                                    correctOption.getOptionTextAr());
                    String correctNl =
                            roadSignReferenceTextResolver.resolveNl(
                                    correctOption.getOptionTextNl());
                    String correctFr =
                            roadSignReferenceTextResolver.resolveFr(
                                    correctOption.getOptionTextFr());

                    return IncorrectQuestionDTO.builder()
                            .questionId(question.getId())
                            .questionTextEn(
                                    roadSignReferenceTextResolver.resolveEn(
                                            question.getQuestionEn()))
                            .questionTextAr(
                                    roadSignReferenceTextResolver.resolveAr(
                                            question.getQuestionAr()))
                            .questionTextNl(
                                    roadSignReferenceTextResolver.resolveNl(
                                            question.getQuestionNl()))
                            .questionTextFr(
                                    roadSignReferenceTextResolver.resolveFr(
                                            question.getQuestionFr()))
                            .selectedOptionId(selectedOption.getId())
                            .selectedOptionText(selectedEn)
                            .selectedOptionTextEn(selectedEn)
                            .selectedOptionTextAr(selectedAr)
                            .selectedOptionTextNl(selectedNl)
                            .selectedOptionTextFr(selectedFr)
                            .correctOptionId(correctOption.getId())
                            .correctOptionText(correctEn)
                            .correctOptionTextEn(correctEn)
                            .correctOptionTextAr(correctAr)
                            .correctOptionTextNl(correctNl)
                            .correctOptionTextFr(correctFr)
                            .explanationEn(
                                    roadSignReferenceTextResolver.resolveEn(
                                            question.getExplanationEn()))
                            .explanationAr(
                                    roadSignReferenceTextResolver.resolveAr(
                                            question.getExplanationAr()))
                            .explanationNl(
                                    roadSignReferenceTextResolver.resolveNl(
                                            question.getExplanationNl()))
                            .explanationFr(
                                    roadSignReferenceTextResolver.resolveFr(
                                            question.getExplanationFr()))
                            .categoryName(
                                    category != null && category.nameEn() != null
                                            ? category.nameEn()
                                            : messages.get("analytics.category.unknown"))
                            .categoryNameEn(
                                    category == null ? null : category.nameEn())
                            .categoryNameAr(
                                    category == null ? null : category.nameAr())
                            .categoryNameNl(
                                    category == null ? null : category.nameNl())
                            .categoryNameFr(
                                    category == null ? null : category.nameFr())
                            .categoryCode(
                                    category == null ? null : category.code())
                            .contentImageUrl(mediaUrlResolver.resolvePublicUrl(question.getContentImageUrl()))
                            .userAnswerOptionId(selectedOption.getId())
                            .correctAnswerOptionId(correctOption.getId())
                            .typicalErrorType(
                                    question.getTypicalErrorType() != null
                                            ? question.getTypicalErrorType().name()
                                            : null)
                            .build();
                })
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toList());
    }

    /**
     * Get all answered questions (correct and incorrect) for full review.
     */
    private List<AllAnsweredQuestionDTO> getAllAnswers(
            Long examId,
            List<ExamSimulationAnswer> answers) {

        Map<Long, TheoryExamQuestionSnapshot> snapshots =
                loadExamSnapshots(examId);

        Map<Long, Category> currentCategories =
                loadCurrentCategoriesById();

        return answers.stream()
                .map(answer -> {
                    QuizQuestion question = answer.getQuestion();
                    QuizAnswerOption selectedOption = answer.getSelectedOption();

                    if (question == null
                            || (selectedOption == null && !answer.isTimedOut())) {
                        return null;
                    }

                    QuizAnswerOption correctOption =
                            resolveHistoricalCorrectOption(answer, question);

                    if (correctOption == null) {
                        return null;
                    }

                    TheoryExamQuestionSnapshot snapshot =
                            snapshots.get(question.getId());

                    OptionSnapshot selectedSnapshot =
                            snapshotOption(
                                    snapshot,
                                    selectedOption == null
                                            ? null
                                            : selectedOption.getId());

                    OptionSnapshot correctSnapshot =
                            snapshotOption(
                                    snapshot,
                                    correctOption.getId());

                    ExamCategory category =
                            resolveExamCategory(
                                    question,
                                    snapshot,
                                    currentCategories);

                    String selectedEn =
                            snapshot != null
                                    ? snapshotEn(selectedSnapshot)
                                    : selectedOption == null
                                        ? null
                                        : roadSignReferenceTextResolver.resolveEn(
                                                selectedOption.getOptionTextEn());

                    String selectedAr =
                            snapshot != null
                                    ? snapshotAr(selectedSnapshot)
                                    : selectedOption == null
                                        ? null
                                        : roadSignReferenceTextResolver.resolveAr(
                                                selectedOption.getOptionTextAr());

                    String selectedNl =
                            snapshot != null
                                    ? snapshotNl(selectedSnapshot)
                                    : selectedOption == null
                                        ? null
                                        : roadSignReferenceTextResolver.resolveNl(
                                                selectedOption.getOptionTextNl());

                    String selectedFr =
                            snapshot != null
                                    ? snapshotFr(selectedSnapshot)
                                    : selectedOption == null
                                        ? null
                                        : roadSignReferenceTextResolver.resolveFr(
                                                selectedOption.getOptionTextFr());

                    String correctEn =
                            snapshot != null
                                    ? snapshotEn(correctSnapshot)
                                    : roadSignReferenceTextResolver.resolveEn(
                                            correctOption.getOptionTextEn());

                    String correctAr =
                            snapshot != null
                                    ? snapshotAr(correctSnapshot)
                                    : roadSignReferenceTextResolver.resolveAr(
                                            correctOption.getOptionTextAr());

                    String correctNl =
                            snapshot != null
                                    ? snapshotNl(correctSnapshot)
                                    : roadSignReferenceTextResolver.resolveNl(
                                            correctOption.getOptionTextNl());

                    String correctFr =
                            snapshot != null
                                    ? snapshotFr(correctSnapshot)
                                    : roadSignReferenceTextResolver.resolveFr(
                                            correctOption.getOptionTextFr());

                    return AllAnsweredQuestionDTO.builder()
                            .questionId(question.getId())
                            .questionTextEn(
                                    snapshot != null
                                            ? snapshotEn(snapshot.questionText())
                                            : roadSignReferenceTextResolver.resolveEn(
                                                    question.getQuestionEn()))
                            .questionTextAr(
                                    snapshot != null
                                            ? snapshotAr(snapshot.questionText())
                                            : roadSignReferenceTextResolver.resolveAr(
                                                    question.getQuestionAr()))
                            .questionTextNl(
                                    snapshot != null
                                            ? snapshotNl(snapshot.questionText())
                                            : roadSignReferenceTextResolver.resolveNl(
                                                    question.getQuestionNl()))
                            .questionTextFr(
                                    snapshot != null
                                            ? snapshotFr(snapshot.questionText())
                                            : roadSignReferenceTextResolver.resolveFr(
                                                    question.getQuestionFr()))
                            .selectedOptionId(
                                    selectedOption == null
                                            ? null
                                            : selectedOption.getId())
                            .selectedOptionText(selectedEn)
                            .selectedOptionTextEn(selectedEn)
                            .selectedOptionTextAr(selectedAr)
                            .selectedOptionTextNl(selectedNl)
                            .selectedOptionTextFr(selectedFr)
                            .correctOptionId(correctOption.getId())
                            .correctOptionText(correctEn)
                            .correctOptionTextEn(correctEn)
                            .correctOptionTextAr(correctAr)
                            .correctOptionTextNl(correctNl)
                            .correctOptionTextFr(correctFr)
                            .explanationEn(
                                    snapshot != null
                                            ? snapshotEn(snapshot.explanation())
                                            : roadSignReferenceTextResolver.resolveEn(
                                                    question.getExplanationEn()))
                            .explanationAr(
                                    snapshot != null
                                            ? snapshotAr(snapshot.explanation())
                                            : roadSignReferenceTextResolver.resolveAr(
                                                    question.getExplanationAr()))
                            .explanationNl(
                                    snapshot != null
                                            ? snapshotNl(snapshot.explanation())
                                            : roadSignReferenceTextResolver.resolveNl(
                                                    question.getExplanationNl()))
                            .explanationFr(
                                    snapshot != null
                                            ? snapshotFr(snapshot.explanation())
                                            : roadSignReferenceTextResolver.resolveFr(
                                                    question.getExplanationFr()))
                            .categoryName(
                                    category != null && category.nameEn() != null
                                            ? category.nameEn()
                                            : messages.get("analytics.category.unknown"))
                            .categoryNameEn(
                                    category == null ? null : category.nameEn())
                            .categoryNameAr(
                                    category == null ? null : category.nameAr())
                            .categoryNameNl(
                                    category == null ? null : category.nameNl())
                            .categoryNameFr(
                                    category == null ? null : category.nameFr())
                            .categoryCode(
                                    category == null ? null : category.code())
                            .contentImageUrl(mediaUrlResolver.resolvePublicUrl(
                                    snapshot != null
                                            ? snapshot.contentImageUrl()
                                            : question.getContentImageUrl()))
                            .isCorrect(answer.getIsCorrect())
                            .wasTimeout(answer.isTimedOut())
                            .difficulty(
                                    snapshot != null
                                            ? snapshot.difficulty()
                                            : question.getDifficultyLevel() == null
                                                ? null
                                                : question.getDifficultyLevel().name())
                            .build();
                })
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toList());
    }

    private Map<Long, TheoryExamQuestionSnapshot> loadExamSnapshots(Long examId) {
        Map<Long, TheoryExamQuestionSnapshot> snapshots = new HashMap<>();

        for (ExamSimulationQuestion examQuestion
                : examQuestionRepository.findByExamIdOrderByQuestionOrder(examId)) {

            TheoryExamQuestionSnapshot snapshot =
                    questionSnapshotService.read(examQuestion);

            if (snapshot != null) {
                snapshots.put(
                        examQuestion.getQuestionId(),
                        snapshot);
            }
        }

        return snapshots;
    }

    private Map<Long, Category> loadCurrentCategoriesById() {
        return categoryRepository.findAll().stream()
                .filter(category -> category.getId() != null)
                .collect(Collectors.toMap(
                        Category::getId,
                        category -> category));
    }

    private ExamCategory resolveExamCategory(
            QuizQuestion question,
            TheoryExamQuestionSnapshot snapshot,
            Map<Long, Category> currentCategories) {

        CategorySnapshot storedCategory =
                snapshot == null
                        ? null
                        : snapshot.category();

        if (storedCategory != null
                && storedCategory.id() != null) {

            Category current =
                    currentCategories.get(storedCategory.id());

            if (current != null) {
                return new ExamCategory(
                        storedCategory.id(),
                        current.getCode(),
                        current.getNameEn(),
                        current.getNameNl(),
                        current.getNameFr(),
                        current.getNameAr(),
                        current);
            }

            return new ExamCategory(
                    storedCategory.id(),
                    storedCategory.code(),
                    snapshotEn(storedCategory.name()),
                    snapshotNl(storedCategory.name()),
                    snapshotFr(storedCategory.name()),
                    snapshotAr(storedCategory.name()),
                    null);
        }

        Category live =
                question == null
                        ? null
                        : question.getCategory();

        if (live == null || live.getId() == null) {
            return null;
        }

        return new ExamCategory(
                live.getId(),
                live.getCode(),
                live.getNameEn(),
                live.getNameNl(),
                live.getNameFr(),
                live.getNameAr(),
                live);
    }

    private record ExamCategory(
            Long id,
            String code,
            String nameEn,
            String nameNl,
            String nameFr,
            String nameAr,
            Category currentEntity) {
    }

    private static OptionSnapshot snapshotOption(TheoryExamQuestionSnapshot snapshot, Long optionId) {
        if (snapshot == null || optionId == null) {
            return null;
        }
        return snapshot.options().stream()
                .filter(option -> optionId.equals(option.id()))
                .findFirst()
                .orElse(null);
    }

    private static String snapshotEn(OptionSnapshot option) {
        return option == null ? null : snapshotEn(option.text());
    }

    private static String snapshotAr(OptionSnapshot option) {
        return option == null ? null : snapshotAr(option.text());
    }

    private static String snapshotNl(OptionSnapshot option) {
        return option == null ? null : snapshotNl(option.text());
    }

    private static String snapshotFr(OptionSnapshot option) {
        return option == null ? null : snapshotFr(option.text());
    }

    private static String snapshotEn(LocalizedText text) {
        return text == null ? null : text.en();
    }

    private static String snapshotAr(LocalizedText text) {
        return text == null ? null : text.ar();
    }

    private static String snapshotNl(LocalizedText text) {
        return text == null ? null : text.nl();
    }

    private static String snapshotFr(LocalizedText text) {
        return text == null ? null : text.fr();
    }

    private static boolean isSupportedLanguage(String language) {
        return language != null && Set.of("en", "nl", "fr", "ar").contains(language);
    }

    private QuizAnswerOption resolveHistoricalCorrectOption(
            ExamSimulationAnswer answer,
            QuizQuestion question) {
        if (answer.getCorrectOption() != null) {
            return answer.getCorrectOption();
        }
        return question.getOptions().stream()
                .filter(QuizAnswerOption::getIsCorrect)
                .sorted(Comparator.comparing(
                        QuizAnswerOption::getDisplayOrder,
                        Comparator.nullsLast(Integer::compareTo)))
                .findFirst()
                .orElse(null);
    }

    private Integer resolveExamElapsedSeconds(ExamSimulation exam) {
        Integer calculated = calculateElapsedSeconds(
                exam.getStartedAt(),
                exam.getCompletedAt(),
                exam.getTotalQuestions(),
                exam.getPaywallPausedSeconds());
        if (calculated != null) {
            return calculated;
        }

        Integer stored = exam.getTimeTakenSeconds();
        return stored != null && stored > 0 ? stored : null;
    }

    Integer calculateElapsedSeconds(
            Instant startedAt,
            Instant completedAt,
            int totalQuestions,
            long paywallPausedSeconds) {

        if (startedAt == null
                || completedAt == null
                || completedAt.isBefore(startedAt)) {
            return null;
        }

        long wallClockSeconds =
                Duration.between(
                        startedAt,
                        completedAt)
                        .getSeconds();

        long activeElapsedSeconds =
                Math.max(
                        0L,
                        wallClockSeconds
                                - Math.max(
                                        0L,
                                        paywallPausedSeconds));

        long maximumSeconds =
                TheoryExamTiming.totalSeconds(
                        totalQuestions);

        return (int) Math.min(
                activeElapsedSeconds,
                maximumSeconds);
    }

    /**
     * Calculate performance level based on accuracy percentage.
     * Production v2.0 helper method.
     *
     * @param accuracy Accuracy percentage (0-100)
     * @return "EXCELLENT" (≥80%), "GOOD" (≥60%), or "NEEDS_IMPROVEMENT" (<60%)
     */
    private String calculatePerformanceLevel(double accuracy) {
        if (accuracy >= 80.0) {
            return "EXCELLENT";
        } else if (accuracy >= 60.0) {
            return "GOOD";
        } else {
            return "NEEDS_IMPROVEMENT";
        }
    }

    /**
     * Generate personalized recommendation based on exam performance.
     * Production v2.0 helper method.
     *
     * @param passed          Whether user passed the exam
     * @param weakCategories  List of weak category names
     * @param scorePercentage Score percentage (0-100)
     * @param pointsToPass    Points needed to pass (0 if already passed)
     * @return Personalized recommendation message
     */
    private String generateRecommendation(boolean passed, List<String> weakCategories,
            double scorePercentage, int pointsToPass) {
        if (passed) {
            // User passed the exam
            if (weakCategories.isEmpty() && scorePercentage >= 96.0) {
                return messages.get("exam.results.outstanding");
            } else if (weakCategories.isEmpty()) {
                return messages.get("exam.results.excellent");
            } else {
                return messages.get("exam.results.passed_review", String.join(", ", weakCategories));
            }
        } else {
            // User failed the exam
            if (weakCategories.isEmpty()) {
                return messages.get("exam.results.keep_practicing", pointsToPass);
            } else {
                return messages.get(
                        "exam.results.focus_on",
                        String.join(", ", weakCategories),
                        pointsToPass);
            }
        }
    }
}
