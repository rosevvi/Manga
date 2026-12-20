package com.manga.agent.application;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.prompt.AssetConceptPersistenceService;
import com.manga.agent.prompt.PromptDraftConstants;
import com.manga.agent.prompt.PromptDraftService;
import com.manga.dto.ProjectAssetContracts;
import com.manga.service.ProjectAssetService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 章节资产提取事务提交后的容错式自动概念深化服务：
 * 一次性提交本章全部首次新建资产（上限 24 项，标记 {@code autoApply=true}）至独立草稿线程池并行深化，
 * 并在统一有界窗口内轮询等待全部完成；即使个别长耗时推理超出同步等待窗口，步骤完成后仍会由
 * {@link AssetConceptPersistenceService} 自动安全落库，绝不浪费模型调用结果，也绝不覆写已有或人工精修资产。
 */
@Service
@Slf4j
public class AssetConceptEnrichmentService {

    /** 自动概念深化保留给外层章节提取步骤的截止安全余量。 */
    private static final Duration DEADLINE_SAFETY_MARGIN = Duration.ofSeconds(8);

    /** 单字段起草调度服务（路由至独立隔离线程池执行 ASSET_CONCEPT_DESIGNER）。 */
    private final PromptDraftService promptDrafts;
    /** 项目资产持久化更新服务（无持久化服务注入时的降级兜底）。 */
    private final ProjectAssetService assets;
    /** 规范化 JSON 编解码器。 */
    private final ChangeSetCodec codec;
    /** 自动概念深化幂等落库服务（与步骤执行器共享项目锁和基线比对）。 */
    private final AssetConceptPersistenceService conceptPersistence;

    /** 构造生产环境使用的自动概念深化服务。 */
    @Autowired
    public AssetConceptEnrichmentService(
            PromptDraftService promptDrafts,
            ProjectAssetService assets,
            ChangeSetCodec codec,
            AssetConceptPersistenceService conceptPersistence) {
        this.promptDrafts = promptDrafts;
        this.assets = assets;
        this.codec = codec;
        this.conceptPersistence = conceptPersistence;
    }

    /** 兼容既有单元测试的构造入口。 */
    public AssetConceptEnrichmentService(
            PromptDraftService promptDrafts,
            ProjectAssetService assets,
            ChangeSetCodec codec) {
        this(promptDrafts, assets, codec, null);
    }

    /**
     * 一次性提交本章首次新建资产并统一等待其完成概念深化。
     *
     * @param projectId 所属项目主键
     * @param chapterId 所属章节主键
     * @param userId 发起用户主键
     * @param newlyCreatedAssetIds 本章首次新建的资产主键列表
     * @param stepDeadline 外层章节提取步骤的截止时刻（可为空）
     * @return 同步窗口内完成深化的资产数量（未在窗口内完成的任务仍会在后台自动落库）
     */
    public int enrichNewlyCreated(
            long projectId,
            long chapterId,
            long userId,
            List<Long> newlyCreatedAssetIds,
            Instant stepDeadline) {
        return enrichNewlyCreated(projectId, chapterId, userId, newlyCreatedAssetIds, stepDeadline, null);
    }

    /**
     * 一次性提交本章首次新建资产（挂载在父任务下）并统一等待其完成概念深化。
     *
     * @param projectId 所属项目主键
     * @param chapterId 所属章节主键
     * @param userId 发起用户主键
     * @param newlyCreatedAssetIds 本章首次新建的资产主键列表
     * @param stepDeadline 外层章节提取步骤的截止时刻（可为空）
     * @param parentRunId 父任务运行标识（如章节资产识别任务 runId，可为空）
     * @return 同步窗口内完成深化的资产数量（未在窗口内完成的任务仍会在后台自动落库）
     */
    public int enrichNewlyCreated(
            long projectId,
            long chapterId,
            long userId,
            List<Long> newlyCreatedAssetIds,
            Instant stepDeadline,
            String parentRunId) {
        if (newlyCreatedAssetIds == null || newlyCreatedAssetIds.isEmpty()) {
            return 0;
        }
        Duration waitBudget = remainingBudget(stepDeadline);
        if (waitBudget.isZero() || waitBudget.isNegative()) {
            log.info("Skip auto asset concept enrichment due to step deadline budget projectId={} chapterId={} pending={}",
                    projectId, chapterId, newlyCreatedAssetIds.size());
            return 0;
        }
        List<Long> targets = newlyCreatedAssetIds.stream()
                .distinct()
                .limit(PromptDraftConstants.AUTO_ENRICH_MAX_NEW_ASSETS)
                .toList();
        List<PendingAssetDraft> pending = new ArrayList<>(targets.size());
        for (Long assetId : targets) {
            try {
                PromptDraftService.Result accepted = StringUtils.hasText(parentRunId)
                        ? promptDrafts.startAutoAssetConcept(projectId, userId, chapterId, assetId, parentRunId)
                        : promptDrafts.startAutoAssetConcept(projectId, userId, chapterId, assetId);
                pending.add(new PendingAssetDraft(assetId, accepted));
            } catch (RuntimeException exception) {
                log.warn("Auto asset concept enrichment skipped on start projectId={} chapterId={} assetId={} reason={}",
                        projectId, chapterId, assetId, exception.getMessage());
            }
        }
        if (pending.isEmpty()) {
            return 0;
        }
        int enrichedCount = 0;
        Instant waitDeadline = Instant.now().plus(waitBudget);
        while (!pending.isEmpty()) {
            Iterator<PendingAssetDraft> iterator = pending.iterator();
            while (iterator.hasNext()) {
                PendingAssetDraft item = iterator.next();
                PromptDraftService.Result current;
                try {
                    current = item.accepted().status().isTerminal()
                            ? item.accepted()
                            : promptDrafts.find(projectId, userId, item.accepted().runId());
                } catch (RuntimeException exception) {
                    log.warn("Auto asset concept enrichment poll failed projectId={} chapterId={} assetId={} reason={}",
                            projectId, chapterId, item.assetId(), exception.getMessage());
                    iterator.remove();
                    continue;
                }
                if (!current.status().isTerminal()) {
                    continue;
                }
                iterator.remove();
                if (current.status() == CreativeRunStatus.COMPLETED && StringUtils.hasText(current.value())) {
                    if (ensurePersisted(projectId, userId, item.assetId(), current)) {
                        enrichedCount++;
                    }
                } else {
                    log.warn("Auto asset concept enrichment ended without result projectId={} chapterId={} assetId={} status={} error={}",
                            projectId, chapterId, item.assetId(), current.status(), current.errorMessage());
                }
            }
            if (pending.isEmpty()) {
                break;
            }
            long remainingMillis = Duration.between(Instant.now(), waitDeadline).toMillis();
            if (remainingMillis <= 0L) {
                log.info("Auto asset concept enrichment sync wait window reached; remaining={} tasks will continue and auto-apply in background projectId={} chapterId={} enriched={}/{}",
                        pending.size(), projectId, chapterId, enrichedCount, targets.size());
                break;
            }
            long sleepMillis = Math.min(PromptDraftConstants.DIRECTOR_SYNC_POLL_INTERVAL_MILLIS, remainingMillis);
            try {
                Thread.sleep(sleepMillis);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        log.info("Auto asset concept enrichment finished projectId={} chapterId={} enriched={}/{} stillRunningInBackground={}",
                projectId, chapterId, enrichedCount, targets.size(), pending.size());
        return enrichedCount;
    }

    /** 幂等确保已完成任务在返回给调用方前已落库，消除与步骤执行线程的微秒级竞态。 */
    private boolean ensurePersisted(long projectId, long userId, long assetId, PromptDraftService.Result completed) {
        try {
            if (conceptPersistence != null) {
                conceptPersistence.applyRunIfApplicable(projectId, userId, completed.runId());
                return true;
            }
            ProjectAssetContracts.Fields enrichedFields = codec.read(completed.value(), ProjectAssetContracts.Fields.class);
            if (StringUtils.hasText(enrichedFields.displayName())) {
                assets.edit(projectId, assetId, userId, enrichedFields);
                return true;
            }
            return false;
        } catch (RuntimeException exception) {
            log.warn("Auto asset concept enrichment persistence check failed projectId={} assetId={} reason={}",
                    projectId, assetId, exception.getMessage());
            return false;
        }
    }

    /** 计算统一同步等待预算，始终低于同步上限与外层步骤截止余量。 */
    private static Duration remainingBudget(Instant stepDeadline) {
        Duration configured = PromptDraftConstants.AUTO_ENRICH_SYNC_WAIT_TIMEOUT;
        if (stepDeadline == null) {
            return configured;
        }
        Duration remaining = Duration.between(Instant.now(), stepDeadline).minus(DEADLINE_SAFETY_MARGIN);
        if (remaining.isZero() || remaining.isNegative()) {
            return Duration.ZERO;
        }
        return remaining.compareTo(configured) < 0 ? remaining : configured;
    }

    private record PendingAssetDraft(long assetId, PromptDraftService.Result accepted) {}
}
