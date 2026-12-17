package com.readyroad.readyroadbackend.marketing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.readyroad.readyroadbackend.marketing.approval.ApprovalMetadata;
import com.readyroad.readyroadbackend.marketing.approval.ApprovalService;
import com.readyroad.readyroadbackend.marketing.admin.MarketingAdminPlatformService;
import com.readyroad.readyroadbackend.marketing.domain.AgentDefinition;
import com.readyroad.readyroadbackend.marketing.domain.AgentSchedule;
import com.readyroad.readyroadbackend.marketing.domain.AgentTask;
import com.readyroad.readyroadbackend.marketing.domain.ApprovalDecision;
import com.readyroad.readyroadbackend.marketing.domain.TaskAttemptStatus;
import com.readyroad.readyroadbackend.marketing.domain.TaskPriority;
import com.readyroad.readyroadbackend.marketing.domain.TaskStatus;
import com.readyroad.readyroadbackend.marketing.repository.AgentApprovalRepository;
import com.readyroad.readyroadbackend.marketing.repository.AgentDefinitionRepository;
import com.readyroad.readyroadbackend.marketing.repository.AgentExecutionLogRepository;
import com.readyroad.readyroadbackend.marketing.repository.AgentScheduleRepository;
import com.readyroad.readyroadbackend.marketing.repository.AgentSettingRepository;
import com.readyroad.readyroadbackend.marketing.repository.AgentTaskAttemptRepository;
import com.readyroad.readyroadbackend.marketing.repository.AgentTaskRepository;
import com.readyroad.readyroadbackend.marketing.repository.MarketingAuditLogRepository;
import com.readyroad.readyroadbackend.marketing.schedule.MarketingScheduleService;
import com.readyroad.readyroadbackend.marketing.settings.AgentSettingsService;
import com.readyroad.readyroadbackend.marketing.task.ClaimedTask;
import com.readyroad.readyroadbackend.marketing.task.CreateMarketingTaskCommand;
import com.readyroad.readyroadbackend.marketing.task.TaskClaimService;
import com.readyroad.readyroadbackend.marketing.task.TaskCreationResult;
import com.readyroad.readyroadbackend.marketing.task.TaskCreationService;
import com.readyroad.readyroadbackend.marketing.task.MarketingTaskExecutionException;
import com.readyroad.readyroadbackend.marketing.task.TaskExecutionService;
import com.readyroad.readyroadbackend.marketing.worker.MarketingTaskDispatcher;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import com.readyroad.readyroadbackend.testsupport.PostgresTestDatabase;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("postgresql")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MarketingPostgreSqlIntegrationTest {

    private static final Set<String> EXPECTED_TABLES = Set.of(
            "agent_definitions",
            "agent_tasks",
            "agent_task_attempts",
            "agent_execution_logs",
            "agent_approvals",
            "agent_settings",
            "agent_schedules",
            "audit_logs");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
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
                () -> "bWFya2V0aW5nLXRlc3Qtand0LXNlY3JldC1ub3QtZm9yLXByb2R1Y3Rpb24tMjAyNg==");
        registry.add("readyroad.admin.default-password", () -> "Marketing-Test-Only-2026!");
    }

    @Autowired AgentDefinitionRepository definitionRepository;
    @Autowired AgentTaskRepository taskRepository;
    @Autowired AgentTaskAttemptRepository attemptRepository;
    @Autowired AgentExecutionLogRepository executionLogRepository;
    @Autowired AgentApprovalRepository approvalRepository;
    @Autowired AgentSettingRepository settingRepository;
    @Autowired AgentScheduleRepository scheduleRepository;
    @Autowired MarketingAuditLogRepository auditRepository;
    @Autowired TaskCreationService creationService;
    @Autowired TaskClaimService claimService;
    @Autowired TaskExecutionService executionService;
    @Autowired ApprovalService approvalService;
    @Autowired MarketingScheduleService scheduleService;
    @Autowired AgentSettingsService settingsService;
    @Autowired MarketingAdminPlatformService adminPlatformService;
    @Autowired MarketingTaskDispatcher dispatcher;
    @Autowired ObjectMapper objectMapper;
    @Autowired DataSource dataSource;
    @Autowired com.readyroad.readyroadbackend.marketing.config.MarketingProperties properties;

    @BeforeEach
    void cleanMarketingTables() {
        properties.setAutomaticTasksEnabled(false);
        executionLogRepository.deleteAll();
        auditRepository.deleteAll();
        approvalRepository.deleteAll();
        attemptRepository.deleteAll();
        taskRepository.deleteAllInBatch();
        settingRepository.deleteAll();
        scheduleRepository.deleteAll();
        definitionRepository.deleteAll();
        definitionRepository.save(new AgentDefinition("TEST_AGENT", "Test agent", true));
    }

    @Test
    void migrationCreatesOnlyTheEightApprovedInfrastructureTables() {
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        List<String> tables = jdbc.queryForList("""
                SELECT table_name
                FROM information_schema.tables
                WHERE table_schema = 'public'
                  AND table_name IN (
                    'agent_definitions', 'agent_tasks', 'agent_task_attempts',
                    'agent_execution_logs', 'agent_approvals', 'agent_settings',
                    'agent_schedules', 'audit_logs'
                  )
                """, String.class);

        assertThat(new HashSet<>(tables)).isEqualTo(EXPECTED_TABLES);
    }

    @Test
    void duplicateIdempotencyKeyReturnsTheOriginalTaskWithoutCreatingAnotherTask() {
        CreateMarketingTaskCommand command = command("SYNC", "same-key", TaskPriority.NORMAL,
                ApprovalMetadata.standingOwnerAuthorization());

        TaskCreationResult first = creationService.create(command);
        TaskCreationResult duplicate = creationService.create(command);

        assertThat(first.created()).isTrue();
        assertThat(duplicate.created()).isFalse();
        assertThat(duplicate.task().getId()).isEqualTo(first.task().getId());
        assertThat(taskRepository.count()).isOne();
        assertThat(auditRepository.countByEventType("DUPLICATE_TASK_REJECTED")).isOne();
    }

    @Test
    void standingAuthorizationIsRecordedAgainstTheInitialPayloadVersion() {
        AgentTask task = creationService.create(command(
                "STANDING_APPROVAL", "standing-approval", TaskPriority.NORMAL,
                ApprovalMetadata.standingOwnerAuthorization())).task();

        assertThat(approvalRepository.findByTaskIdAndPayloadVersion(task.getId(), 1))
                .get()
                .satisfies(approval -> {
                    assertThat(approval.getDecision()).isEqualTo(ApprovalDecision.APPROVED);
                    assertThat(approval.getApprovedBy()).isEqualTo("SYSTEM");
                    assertThat(approval.getApprovalSource()).isEqualTo("MASTER_SPEC_V3");
                });
    }

    @Test
    void claimsAtMostTenTasksOrderedByPriorityThenCreationTime() {
        IntStream.range(0, 6).forEach(index -> creationService.create(
                command("LOW_" + index, "low-" + index, TaskPriority.LOW,
                        ApprovalMetadata.standingOwnerAuthorization())));
        IntStream.range(0, 6).forEach(index -> creationService.create(
                command("CRITICAL_" + index, "critical-" + index, TaskPriority.CRITICAL,
                        ApprovalMetadata.standingOwnerAuthorization())));

        List<ClaimedTask> claimed = claimService.claimNextBatch("worker-priority");

        assertThat(claimed).hasSize(10);
        assertThat(claimed.subList(0, 6)).allMatch(task -> task.priority() == TaskPriority.CRITICAL);
        assertThat(claimed.subList(6, 10)).allMatch(task -> task.priority() == TaskPriority.LOW);
    }

    @Test
    void twoWorkersCannotClaimTheSameTask() throws Exception {
        IntStream.range(0, 20).forEach(index -> creationService.create(
                command("CONCURRENT_" + index, "concurrent-" + index, TaskPriority.NORMAL,
                        ApprovalMetadata.standingOwnerAuthorization())));

        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<List<ClaimedTask>> firstClaim = () -> {
                start.await();
                return claimService.claimNextBatch("worker-one");
            };
            Callable<List<ClaimedTask>> secondClaim = () -> {
                start.await();
                return claimService.claimNextBatch("worker-two");
            };
            Future<List<ClaimedTask>> first = executor.submit(firstClaim);
            Future<List<ClaimedTask>> second = executor.submit(secondClaim);
            start.countDown();

            List<Long> firstIds = first.get().stream().map(ClaimedTask::taskId).toList();
            List<Long> secondIds = second.get().stream().map(ClaimedTask::taskId).toList();

            assertThat(firstIds).hasSize(10);
            assertThat(secondIds).hasSize(10);
            assertThat(firstIds).doesNotContainAnyElementsOf(secondIds);
            assertThat(taskRepository.countByStatus(TaskStatus.RUNNING)).isEqualTo(20);
        }
    }

    @Test
    void expiredWorkerLockInterruptsTheAttemptAndSchedulesTheApprovedRetry() {
        AgentTask task = creationService.create(command(
                "EXPIRE", "lock-expiry", TaskPriority.NORMAL,
                ApprovalMetadata.standingOwnerAuthorization())).task();
        claimService.claimNextBatch("expired-worker");
        AgentTask running = taskRepository.findById(task.getId()).orElseThrow();
        running.setLockExpiresAt(Instant.now().minusSeconds(1));
        taskRepository.saveAndFlush(running);

        assertThat(claimService.claimNextBatch("recovery-worker")).isEmpty();

        AgentTask recovered = taskRepository.findById(task.getId()).orElseThrow();
        assertThat(recovered.getStatus()).isEqualTo(TaskStatus.RETRY_SCHEDULED);
        assertThat(recovered.getNextRetryAt()).isAfter(Instant.now().plusSeconds(4 * 60));
        assertThat(attemptRepository
                .findFirstByTaskIdAndStatusOrderByAttemptNumberDesc(task.getId(), TaskAttemptStatus.INTERRUPTED))
                .isPresent();
    }

    @Test
    void approvalIsBoundToTheCurrentPayloadSnapshot() {
        AgentTask task = creationService.create(command(
                "APPROVE", "human-approval", TaskPriority.HIGH,
                ApprovalMetadata.humanApproval("MASTER_SPEC_V3"))).task();

        task.setPayload(objectMapper.createObjectNode().put("changed", true));
        taskRepository.saveAndFlush(task);

        assertThatThrownBy(() -> approvalService.approve(task.getId(), "admin", "reviewed"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("stale");
    }

    @Test
    void retryableExecutionFailureUsesTheApprovedFiveMinuteDelay() {
        AgentTask task = creationService.create(command(
                "RETRY", "retryable", TaskPriority.NORMAL,
                ApprovalMetadata.standingOwnerAuthorization())).task();
        claimService.claimNextBatch("retry-worker");

        executionService.fail(task.getId(), "retry-worker",
                new MarketingTaskExecutionException("HTTP_503", "Temporary upstream outage"));

        AgentTask failed = taskRepository.findById(task.getId()).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(TaskStatus.RETRY_SCHEDULED);
        assertThat(failed.getNextRetryAt()).isAfter(Instant.now().plusSeconds(4 * 60));
        assertThat(failed.getLockedBy()).isNull();
    }

    @Test
    void nonRetryableExecutionFailureFailsImmediately() {
        AgentTask task = creationService.create(command(
                "PERMANENT_FAILURE", "permanent-failure", TaskPriority.NORMAL,
                ApprovalMetadata.standingOwnerAuthorization())).task();
        claimService.claimNextBatch("permanent-worker");

        executionService.fail(task.getId(), "permanent-worker",
                new MarketingTaskExecutionException("INVALID_CREDENTIALS", "Credentials rejected"));

        AgentTask failed = taskRepository.findById(task.getId()).orElseThrow();
        assertThat(failed.getStatus()).isEqualTo(TaskStatus.FAILED);
        assertThat(failed.getNextRetryAt()).isNull();
        assertThat(failed.getLockedBy()).isNull();
    }

    @Test
    void manualRetryCreatesANewTaskLinkedToTheFailedTask() {
        AgentTask original = creationService.create(command(
                "MANUAL_RETRY", "manual-retry-original", TaskPriority.HIGH,
                ApprovalMetadata.standingOwnerAuthorization())).task();
        claimService.claimNextBatch("manual-retry-worker");
        executionService.fail(original.getId(), "manual-retry-worker",
                new MarketingTaskExecutionException("INVALID_CREDENTIALS", "Credentials rejected"));

        var response = adminPlatformService.retry(original.getId(), "admin");

        AgentTask replacement = taskRepository.findById(response.id()).orElseThrow();
        assertThat(replacement.getId()).isNotEqualTo(original.getId());
        assertThat(replacement.getParentTaskId()).isEqualTo(original.getId());
        assertThat(replacement.getSourceType()).isEqualTo("MANUAL_RETRY");
        assertThat(replacement.getStatus()).isEqualTo(TaskStatus.PENDING);
        assertThat(replacement.getIdempotencyKey()).startsWith("manual-retry-" + original.getId() + "-");
        assertThat(taskRepository.findById(original.getId()).orElseThrow().getStatus())
                .isEqualTo(TaskStatus.FAILED);
    }

    @Test
    void approvedAgentControlRunsThroughTheExistingWorkerAndAuditFlow() {
        definitionRepository.saveAndFlush(new AgentDefinition(
                MarketingAdminPlatformService.ADMIN_AGENT_TYPE,
                "ReadyRoad Marketing Admin Platform",
                true));

        var requested = adminPlatformService.requestAgentEnabledChange(
                "TEST_AGENT", false, "postgres-agent-control", "admin");
        assertThat(requested.status()).isEqualTo("WAITING_APPROVAL");
        assertThat(definitionRepository.findByAgentType("TEST_AGENT").orElseThrow().isEnabled()).isTrue();

        approvalService.approve(requested.id(), "admin", "Approved agent shutdown");
        ClaimedTask claimed = claimService.claimNextBatch("admin-control-worker").stream()
                .filter(task -> task.taskId().equals(requested.id()))
                .findFirst()
                .orElseThrow();
        dispatcher.dispatch(claimed);
        executionService.complete(requested.id(), "admin-control-worker");

        assertThat(definitionRepository.findByAgentType("TEST_AGENT").orElseThrow().isEnabled()).isFalse();
        assertThat(taskRepository.findById(requested.id()).orElseThrow().getStatus())
                .isEqualTo(TaskStatus.COMPLETED);
        assertThat(auditRepository.countByEventType("AGENT_DISABLED")).isOne();
    }

    @Test
    void humanApprovalApprovesOnlyTheCurrentPayloadVersionAndWritesAudit() {
        AgentTask task = creationService.create(command(
                "APPROVAL_SUCCESS", "approval-success", TaskPriority.HIGH,
                ApprovalMetadata.humanApproval("MASTER_SPEC_V3"))).task();

        approvalService.approve(task.getId(), "admin", "Reviewed current payload");

        AgentTask approved = taskRepository.findById(task.getId()).orElseThrow();
        assertThat(approved.getStatus()).isEqualTo(TaskStatus.APPROVED);
        assertThat(approved.getApprovedBy()).isEqualTo("admin");
        assertThat(approvalRepository.findByTaskIdAndPayloadVersion(task.getId(), 1))
                .get()
                .extracting(approval -> approval.getDecision())
                .isEqualTo(ApprovalDecision.APPROVED);
        assertThat(auditRepository.countByEventType("TASK_APPROVED")).isOne();
    }

    @Test
    void approvedFutureTaskRemainsScheduledUntilItsDueTime() {
        Instant future = Instant.now().plusSeconds(3600);
        CreateMarketingTaskCommand scheduled = new CreateMarketingTaskCommand(
                "TEST_AGENT",
                "FUTURE_APPROVAL",
                objectMapper.createObjectNode().put("safe", true),
                TaskPriority.NORMAL,
                future,
                "integration-test",
                "future-approval",
                "correlation-future-approval",
                null,
                "TEST",
                "future-approval",
                ApprovalMetadata.humanApproval("MASTER_SPEC_V3"));
        AgentTask task = creationService.create(scheduled).task();

        approvalService.approve(task.getId(), "admin", "Approved for future execution");

        assertThat(taskRepository.findById(task.getId()).orElseThrow().getStatus())
                .isEqualTo(TaskStatus.SCHEDULED);
        assertThat(claimService.claimNextBatch("early-worker")).isEmpty();
    }

    @Test
    void changedApprovedPayloadRequiresANewApprovalOutsideStandingAuthorization() {
        AgentTask task = creationService.create(command(
                "APPROVAL_RENEWAL", "approval-renewal", TaskPriority.HIGH,
                ApprovalMetadata.humanApproval("MASTER_SPEC_V3"))).task();
        approvalService.approve(task.getId(), "admin", "Initial approval");

        approvalService.replaceApprovedPayload(
                task.getId(),
                objectMapper.createObjectNode().put("safe", "updated"),
                false,
                "admin");

        AgentTask updated = taskRepository.findById(task.getId()).orElseThrow();
        assertThat(updated.getPayloadVersion()).isEqualTo(2);
        assertThat(updated.getStatus()).isEqualTo(TaskStatus.WAITING_APPROVAL);
        assertThat(updated.getApprovedBy()).isNull();
        assertThat(approvalRepository.findByTaskIdAndPayloadVersion(task.getId(), 2))
                .get()
                .extracting(approval -> approval.getDecision())
                .isEqualTo(ApprovalDecision.PENDING);
    }

    @Test
    void schedulerCreatesATaskInsteadOfExecutingWorkDirectly() {
        AgentSchedule schedule = new AgentSchedule();
        schedule.setAgentType("TEST_AGENT");
        schedule.setScheduleKey("test-minute");
        schedule.setTaskType("SCHEDULED_TEST");
        schedule.setCronExpression("0 * * * * *");
        schedule.setPayload(objectMapper.createObjectNode().put("safe", true));
        schedule.setEnabled(true);
        schedule.setNextRunAt(Instant.now().minusSeconds(1));
        schedule = scheduleRepository.saveAndFlush(schedule);

        assertThat(properties.isAutomaticTasksEnabled()).isFalse();
        assertThat(adminPlatformService.overview().automaticTasksEnabled()).isFalse();
        assertThat(scheduleService.enqueueDueSchedules()).isZero();
        assertThat(taskRepository.count()).isZero();
        assertThat(scheduleRepository.findById(schedule.getId()).orElseThrow().getLastRunAt()).isNull();

        properties.setAutomaticTasksEnabled(true);
        assertThat(scheduleService.enqueueDueSchedules()).isOne();

        assertThat(taskRepository.count()).isOne();
        AgentSchedule updated = scheduleRepository.findById(schedule.getId()).orElseThrow();
        assertThat(updated.getLastRunAt()).isNotNull();
        assertThat(updated.getNextRunAt()).isAfter(updated.getLastRunAt());
        assertThat(taskRepository.findAll().getFirst().getStatus()).isEqualTo(TaskStatus.PENDING);
    }

    @Test
    void manualModeCancelsLegacyAutomaticTasksWithoutAttemptsOrRetries() {
        for (String actor : List.of("MARKETING_SCHEDULER", "ANALYTICS_WORKER", "STRATEGY_WORKER")) {
            AgentTask task = creationService.create(command("AUTO", actor, TaskPriority.NORMAL,
                    ApprovalMetadata.standingOwnerAuthorization())).task();
            task.setCreatedBy(actor);
            task.setStatus(TaskStatus.RETRY_SCHEDULED);
            task.setNextRetryAt(Instant.now().minusSeconds(1));
            taskRepository.saveAndFlush(task);
        }
        AgentTask requested = creationService.create(command("MANUAL", "manual", TaskPriority.NORMAL,
                ApprovalMetadata.standingOwnerAuthorization())).task();

        assertThat(claimService.claimNextBatch("manual-worker"))
                .extracting(ClaimedTask::taskId).containsExactly(requested.getId());
        assertThat(taskRepository.countByStatus(TaskStatus.CANCELLED)).isEqualTo(3);
        assertThat(attemptRepository.count()).isOne();
        assertThat(auditRepository.countByEventType("TASK_CANCELLED")).isEqualTo(3);
        assertThat(claimService.claimNextBatch("manual-worker")).isEmpty();
        assertThat(auditRepository.countByEventType("TASK_CANCELLED")).isEqualTo(3);
    }

    @Test
    void manualModeAllowsSameAgentApprovalChildrenButBlocksCrossAgentChildren() {
        AgentTask parent = creationService.create(command("REQUEST", "request-parent", TaskPriority.NORMAL,
                ApprovalMetadata.standingOwnerAuthorization())).task();
        parent.setStatus(TaskStatus.COMPLETED);
        taskRepository.saveAndFlush(parent);
        AgentTask child = creationService.create(command("PUBLISH", "requested-child", TaskPriority.NORMAL,
                ApprovalMetadata.standingOwnerAuthorization())).task();
        child.setCreatedBy("SYSTEM");
        child.setParentTaskId(parent.getId());
        taskRepository.saveAndFlush(child);

        definitionRepository.saveAndFlush(new AgentDefinition("OTHER_AGENT", "Other agent", true));
        AgentTask unrelated = creationService.create(command("FAN_OUT", "unrelated-child", TaskPriority.NORMAL,
                ApprovalMetadata.standingOwnerAuthorization())).task();
        unrelated.setAgentType("OTHER_AGENT");
        unrelated.setCreatedBy("SYSTEM");
        unrelated.setParentTaskId(parent.getId());
        taskRepository.saveAndFlush(unrelated);

        assertThat(claimService.claimNextBatch("requested-worker"))
                .extracting(ClaimedTask::taskId).containsExactly(child.getId());
        assertThat(taskRepository.findById(unrelated.getId()).orElseThrow().getStatus())
                .isEqualTo(TaskStatus.CANCELLED);
    }

    @Test
    void manualRetryIsANewExplicitRequestEvenWhenOriginalWasAutomatic() {
        AgentTask original = creationService.create(command("RETRY_AUTO", "retry-auto", TaskPriority.NORMAL,
                ApprovalMetadata.standingOwnerAuthorization())).task();
        original.setCreatedBy("MARKETING_SCHEDULER");
        original.setStatus(TaskStatus.FAILED);
        taskRepository.saveAndFlush(original);

        var replacement = adminPlatformService.retry(original.getId(), "admin");

        assertThat(claimService.claimNextBatch("explicit-retry-worker"))
                .extracting(ClaimedTask::taskId).containsExactly(replacement.id());
        assertThat(taskRepository.findById(original.getId()).orElseThrow().getStatus()).isEqualTo(TaskStatus.FAILED);
    }

    @Test
    void automaticModeCanClaimScheduledTasksWhenExplicitlyEnabled() {
        properties.setAutomaticTasksEnabled(true);
        AgentTask task = creationService.create(command("SCHEDULED", "auto-opt-in", TaskPriority.NORMAL,
                ApprovalMetadata.standingOwnerAuthorization())).task();
        task.setCreatedBy("MARKETING_SCHEDULER");
        task.setSourceType("AGENT_SCHEDULE");
        taskRepository.saveAndFlush(task);
        assertThat(claimService.claimNextBatch("opt-in-worker"))
                .extracting(ClaimedTask::taskId).containsExactly(task.getId());
    }

    @Test
    void agentSettingsRejectSecretBearingKeys() {
        assertThatThrownBy(() -> settingsService.saveNonSecret(
                "TEST_AGENT",
                "google_oauth_refresh_token",
                objectMapper.createObjectNode().put("value", "must-not-be-stored"),
                "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Secrets");
        assertThat(settingRepository.count()).isZero();
    }

    @Test
    void agentSettingsRejectNestedSecretBearingFields() {
        assertThatThrownBy(() -> settingsService.saveNonSecret(
                "TEST_AGENT",
                "integration_config",
                objectMapper.createObjectNode()
                        .set("provider", objectMapper.createObjectNode().put("access_token", "must-not-be-stored")),
                "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Secrets");
        assertThat(settingRepository.count()).isZero();
    }

    private CreateMarketingTaskCommand command(
            String taskType,
            String idempotencyKey,
            TaskPriority priority,
            ApprovalMetadata approvalMetadata) {
        return new CreateMarketingTaskCommand(
                "TEST_AGENT",
                taskType,
                objectMapper.createObjectNode().put("safe", true),
                priority,
                null,
                "integration-test",
                idempotencyKey,
                "correlation-" + idempotencyKey,
                null,
                "TEST",
                idempotencyKey,
                approvalMetadata);
    }
}
