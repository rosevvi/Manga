package com.manga.agent.execution;

import com.manga.agent.capability.InMemoryCapabilitySchemaStore;

import com.manga.agent.application.CreativeEventService;
import com.manga.agent.domain.CreativeEventType;
import com.manga.agent.generation.GenerationError;
import com.manga.agent.generation.GenerationJobStatus;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.entity.CreativeStep;
import com.manga.entity.GenerationJob;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.GenerationJobRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 Step 原子领取、owner epoch 围栏和重启后的租约恢复。
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(InMemoryCapabilitySchemaStore.class)
class CreativeStepPersistenceTests {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private CreativeStepRepository stepRepository;

    @Autowired
    private CreativeStepRecoveryService recoveryService;

    @Autowired
    private CreativeEventService eventService;

    @Autowired
    private CreativeRunRepository runRepository;

    @Autowired
    private GenerationJobRepository jobRepository;

    /** 锁内只读取图片作业元数据，退避保留结果，终态释放暂存图片。 */
    @Test
    @Transactional
    void shouldKeepImagePayloadOutsideJobLockAndClearItOnCompletion() {
        LocalDateTime now = LocalDateTime.now();
        var submitted = insertImageJob(now);
        runRepository.lockByRunId(submitted.getRunId());
        var response = jobRepository.lock(submitted.getJobId());
        String image = "abcd".repeat(1024);
        response.setStatus(GenerationJobStatus.MATERIALIZING);
        response.setResultBase64(image);
        jobRepository.saveResponse(response, 1L);

        var materializing = jobRepository.lock(submitted.getJobId());
        assertThat(materializing.getResultBase64()).isNull();
        assertThat(jobRepository.materializationBase64(materializing)).isEqualTo(image);

        materializing.setErrorCode(GenerationError.DATABASE_BUSY.code());
        materializing.setOwnerEpoch(2L);
        jobRepository.save(materializing, 1L);
        assertThat(jobRepository.materializationBase64(submitted)).isNull();
        assertThat(jobRepository.materializationBase64(materializing)).isEqualTo(image);
        submitted.setOwnerEpoch(2L);
        submitted.setOwnerInstanceId("test:other-worker");
        assertThat(jobRepository.materializationBase64(submitted)).isNull();

        materializing.setLeaseUntil(now.minusMinutes(1));
        jobRepository.save(materializing, 2L);
        assertThat(jobRepository.materializationBase64(materializing)).isNull();

        materializing.setStatus(GenerationJobStatus.SUCCEEDED);
        jobRepository.save(materializing, 2L);
        assertThat(jdbcTemplate.queryForObject("SELECT result_base64 FROM manga_generation_job WHERE job_id = ?",
                String.class, submitted.getJobId())).isNull();
    }

    /** 多线程竞争同一 scheduleVersion 时只允许一个实例领取成功。 */
    @Test
    void shouldAllowOnlyOneConcurrentClaim() throws Exception {
        String runId = insertRun();
        String stepId = insertStep(runId, "READY", null, 0L, 0, 1L);
        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int index = 0; index < 16; index++) {
                String owner = "test-owner-" + index;
                futures.add(executor.submit(() -> stepRepository.claimReady(stepId, 1L, owner,
                        LocalDateTime.now().plusMinutes(1), "test:concurrency")));
            }
            int successfulClaims = 0;
            for (Future<Boolean> future : futures) {
                if (future.get()) successfulClaims++;
            }

            CreativeStep claimed = stepRepository.findByStepId(stepId).orElseThrow();
            assertThat(successfulClaims).isEqualTo(1);
            assertThat(claimed.getOwnerEpoch()).isEqualTo(1L);
            assertThat(claimed.getAttemptNo()).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
    }

    /** 模拟进程重启后恢复过期 RUNNING Step，并建立新调度版本 Outbox。 */
    @Test
    void shouldRecoverExpiredLeaseAfterRestart() {
        String runId = insertRun();
        String stepId = insertStep(runId, "RUNNING", "stopped-instance", 5L, 1, 1L);
        CreativeStep expired = stepRepository.findByStepId(stepId).orElseThrow();

        CreativeDispatchSignal signal = recoveryService.recover(expired, LocalDateTime.now()).orElseThrow();

        CreativeStep recovered = stepRepository.findByStepId(stepId).orElseThrow();
        assertThat(signal.scheduleVersion()).isEqualTo(2L);
        assertThat(recovered.getStatus().name()).isEqualTo("READY");
        assertThat(recovered.getScheduleVersion()).isEqualTo(2L);
        assertThat(recovered.getOwnerInstanceId()).isNull();
        assertThat(stepRepository.completeOwned(stepId, "stopped-instance", 5L, "{}",
                LocalDateTime.now(), "test:stale-owner")).isFalse();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM manga_creative_dispatch_outbox WHERE step_id = ? AND schedule_version = 2",
                Integer.class, stepId)).isEqualTo(1);
    }

    /** 失联时已有模型调用，恢复扫描应停止该步骤。 */
    @Test
    void shouldNotReplayExpiredStepAfterModelCall() {
        String runId = insertRun();
        String stepId = insertStep(runId, "RUNNING", "lost-worker", 5L, 1, 1L);
        jdbcTemplate.update("""
                INSERT INTO manga_model_call_ledger (call_id, run_id, step_id, owner_epoch, config_id,
                    model_name, blueprint_fingerprint, status, started_at, expires_at, created_by, updated_by)
                VALUES (?, ?, ?, 5, 100, 'test', ?, 'STARTED', ?, ?, 'test', 'test')
                """, UUID.randomUUID().toString(), runId, stepId, "b".repeat(64), LocalDateTime.now().minusMinutes(2), LocalDateTime.now().plusMinutes(3));
        var expired = stepRepository.findByStepId(stepId).orElseThrow();
        assertThat(recoveryService.recover(expired, LocalDateTime.now())).isEmpty();
        var stopped = stepRepository.findByStepId(stepId).orElseThrow();
        assertThat(stopped.getStatus().name()).isEqualTo("FAILED");
        assertThat(stopped.getErrorCode()).isEqualTo("MODEL_RESULT_UNCERTAIN");
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM manga_creative_dispatch_outbox WHERE step_id = ?", Integer.class, stepId)).isZero();
    }

    /** 并发事件提交由 Run 行锁串行分配 sequence，不产生重复或空洞。 */
    @Test
    void shouldAllocateContiguousEventSequenceConcurrently() throws Exception {
        String runId = insertRun();
        ExecutorService executor = Executors.newFixedThreadPool(8);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int index = 0; index < 16; index++) {
                int value = index;
                futures.add(executor.submit(() -> eventService.append(
                        runId, CreativeEventType.CONTENT_DELTA, java.util.Map.of("index", value))));
            }
            for (Future<?> future : futures) future.get();

            List<Long> sequences = jdbcTemplate.queryForList(
                    "SELECT sequence_no FROM manga_creative_event WHERE run_id = ? ORDER BY sequence_no",
                    Long.class, runId);
            assertThat(sequences).containsExactlyElementsOf(
                    java.util.stream.LongStream.rangeClosed(1, 16).boxed().toList());
        } finally {
            executor.shutdownNow();
        }
    }

    /** 插入不绑定会话的最小测试 Run。 */
    private String insertRun() {
        String runId = UUID.randomUUID().toString();
        Long userId = jdbcTemplate.queryForObject("SELECT id FROM manga_user ORDER BY id ASC LIMIT 1", Long.class);
        jdbcTemplate.update("""
                INSERT INTO manga_creative_run (
                    run_id, request_id, request_fingerprint, user_id, trigger_source, operation_type,
                    engine_version, workflow_type, workflow_version, permission_policy, status,
                    deadline_at, next_sequence, created_by, updated_by
                ) VALUES (?, ?, ?, ?, 'CONVERSATION', 'ASSISTANT_CHAT', 'test', 'ASSISTANT_CHAT',
                    'test', 'READ_ONLY', 'QUEUED', ?, 1, 'test:fixture', 'test:fixture')
                """, runId, UUID.randomUUID().toString(), "a".repeat(64), userId,
                LocalDateTime.now().plusMinutes(5));
        return runId;
    }

    /** 插入指定状态和围栏信息的根 Step。 */
    private String insertStep(String runId, String status, String owner, long epoch,
            int attempts, long scheduleVersion) {
        String stepId = UUID.randomUUID().toString();
        LocalDateTime leaseUntil = "RUNNING".equals(status) ? LocalDateTime.now().minusMinutes(1) : null;
        jdbcTemplate.update("""
                INSERT INTO manga_creative_step (
                    step_id, run_id, step_type, status, schedule_version, owner_instance_id,
                    owner_epoch, lease_until, attempt_no, max_attempts, input_json, created_by, updated_by
                ) VALUES (?, ?, 'AGENT_INVOCATION', ?, ?, ?, ?, ?, ?, 3, '{}', 'test:fixture', 'test:fixture')
                """, stepId, runId, status, scheduleVersion, owner, epoch, leaseUntil, attempts);
        return stepId;
    }

    private GenerationJob insertImageJob(LocalDateTime now) {
        String runId = insertRun();
        String stepId = insertStep(runId, "WAITING_JOB", null, 0L, 0, 1L);
        String changeSetId = UUID.randomUUID().toString();
        Long userId = runRepository.findByRunId(runId).orElseThrow().getUserId();
        jdbcTemplate.update("INSERT INTO manga_project (owner_user_id, name, created_by, updated_by) VALUES (?, ?, 'test:fixture', 'test:fixture')",
                userId, runId);
        Long projectId = jdbcTemplate.queryForObject("SELECT id FROM manga_project WHERE name = ?", Long.class, runId);
        jdbcTemplate.update("""
                INSERT INTO manga_creative_change_set (change_set_id, run_id, step_id, user_id, project_id, kind,
                    schema_version, instruction, status, base_project_revision, before_json, payload_json, created_by, updated_by)
                VALUES (?, ?, ?, ?, ?, 'IMAGE_GENERATION', 1, 'test image', 'APPLIED', 1, '{}', '{}', 'test:fixture', 'test:fixture')
                """, changeSetId, runId, stepId, userId, projectId);
        var job = GenerationJob.builder().jobId(UUID.randomUUID().toString()).runId(runId).stepId(stepId)
                .changeSetId(changeSetId).userId(userId).projectId(projectId).targetVisualId(1L)
                .provider(GenerationProviderKey.FAKE).requestJson("{}").status(GenerationJobStatus.SUBMITTING)
                .cancelRequested(false).ownerInstanceId("test:original-worker").ownerEpoch(1L)
                .leaseUntil(now.plusMinutes(5)).nextActionAt(now.plusMinutes(5)).attempts(1)
                .createdBy("test:fixture").updatedBy("test:fixture").build();
        jobRepository.create(job);
        return job;
    }
}
