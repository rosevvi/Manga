package com.manga.agent.application;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.prompt.AssetConceptPersistenceService;
import com.manga.agent.prompt.PromptDraftConstants;
import com.manga.agent.prompt.PromptDraftService;
import com.manga.dto.ProjectAssetContracts;
import com.manga.service.ProjectAssetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 编排章节新资产的批量自动概念深化与有界同步等待。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AssetConceptEnrichmentService {

    private static final Duration DEADLINE_SAFETY_MARGIN = Duration.ofSeconds(8);
    private static final String TASK_LABEL = "asset-concept-enrichment";

    private final PromptDraftService promptDrafts;
    private final ProjectAssetService assets;
    private final ChangeSetCodec codec;
    private final AssetConceptPersistenceService conceptPersistence;
    private final PromptDraftSyncWaiter syncWaiter;

    /**
     * 批量提交本章首次新建资产并在有界窗口内等待概念深化完成。
     *
     * @param projectId 所属项目主键
     * @param chapterId 所属章节主键
     * @param userId 发起用户主键
     * @param newlyCreatedAssetIds 本章新建资产主键列表
     * @param stepDeadline 外层步骤截止时刻（可为空）
     * @return 同步窗口内完成落库的资产数量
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
     * 批量提交挂载在父任务下的新资产深化子任务，并在有界窗口内等待落库确认。
     *
     * @param projectId 所属项目主键
     * @param chapterId 所属章节主键
     * @param userId 发起用户主键
     * @param newlyCreatedAssetIds 本章新建资产主键列表
     * @param stepDeadline 外层步骤截止时刻（可为空）
     * @param parentRunId 父任务运行标识（可为空）
     * @return 同步窗口内完成落库的资产数量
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
        Duration waitBudget = syncWaiter.remainingBudget(
                stepDeadline, PromptDraftConstants.AUTO_ENRICH_SYNC_WAIT_TIMEOUT, DEADLINE_SAFETY_MARGIN);
        if (waitBudget.isZero() || waitBudget.isNegative()) {
            log.info("Skip auto asset concept enrichment due to step deadline budget projectId={} chapterId={} pending={}",
                    projectId, chapterId, newlyCreatedAssetIds.size());
            return 0;
        }
        List<Long> targets = newlyCreatedAssetIds.stream()
                .distinct()
                .limit(PromptDraftConstants.AUTO_ENRICH_MAX_NEW_ASSETS)
                .toList();
        PromptDraftSyncBatchResult result = syncWaiter.submitAndAwait(
                projectId,
                chapterId,
                userId,
                targets,
                waitBudget,
                TASK_LABEL,
                assetId -> startAssetConceptTask(projectId, userId, chapterId, assetId, parentRunId),
                (assetId, completed) -> fallbackPersistAssetConcept(projectId, userId, assetId, completed));
        log.info("Auto asset concept enrichment finished projectId={} chapterId={} enriched={}/{} stillRunningInBackground={}",
                projectId, chapterId, result.succeededCount(), targets.size(), result.stillRunningCount());
        return result.succeededCount();
    }

    /** 提交单条资产自动概念深化子任务。 */
    private PromptDraftService.Result startAssetConceptTask(
            long projectId,
            long userId,
            long chapterId,
            long assetId,
            String parentRunId) {
        return StringUtils.hasText(parentRunId)
                ? promptDrafts.startAutoAssetConcept(projectId, userId, chapterId, assetId, parentRunId)
                : promptDrafts.startAutoAssetConcept(projectId, userId, chapterId, assetId);
    }

    /** 对未返回显式持久化标志的完成结果执行兜底落库。 */
    private boolean fallbackPersistAssetConcept(
            long projectId,
            long userId,
            long assetId,
            PromptDraftService.Result completed) {
        if (conceptPersistence != null) {
            return conceptPersistence.applyRunIfApplicable(projectId, userId, completed.runId());
        }
        ProjectAssetContracts.Fields enrichedFields = codec.read(completed.value(), ProjectAssetContracts.Fields.class);
        if (StringUtils.hasText(enrichedFields.displayName())) {
            assets.edit(projectId, assetId, userId, enrichedFields);
            return true;
        }
        return false;
    }
}
