package com.manga.agent.application;

import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.prompt.PromptDraftConstants;
import com.manga.agent.prompt.PromptDraftService;
import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.service.WorldVisualBibleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Duration;
import java.time.Instant;

/**
 * 章节资产提取与自动概念深化完成后的容错式《世界美术圣经》自动生成与增量更新编排服务：
 * 将圣经生成作为子任务挂载在章节识别父任务下，在有界窗口内同步等待并幂等落库；
 * 若外层步骤截止余量不足或模型长耗时推理超出窗口，后台完成后仍会由步骤执行器自动持久化。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class WorldVisualBibleOrchestrationService {

    /** 提示词草稿与单轮专家任务调度服务。 */
    private final PromptDraftService promptDrafts;
    /** 世界美术圣经持久化服务。 */
    private final WorldVisualBibleService worldVisualBibleService;

    /**
     * 在章节资产提取与新资产概念深化之后，自动建立或增量更新项目的《世界美术圣经》及场景空间拓扑。
     *
     * @param projectId 项目主键
     * @param chapterId 触发提取的章节主键
     * @param userId 发起用户主键
     * @param hasNewlyCreatedAssets 本章是否首次新建了项目资产
     * @param stepDeadline 外层章节提取步骤的截止时刻（可为空）
     * @param parentRunId 章节资产识别父任务运行标识（可为空）
     * @return 是否在同步等待窗口内完成了更新落库
     */
    public boolean refreshAfterChapterExtraction(
            long projectId,
            long chapterId,
            long userId,
            boolean hasNewlyCreatedAssets,
            Instant stepDeadline,
            String parentRunId) {
        boolean bibleAlreadyExists = worldVisualBibleService.hasWorldVisualBible(projectId);
        if (bibleAlreadyExists && !hasNewlyCreatedAssets) {
            return false;
        }
        Duration waitBudget = remainingBudget(stepDeadline);
        if (waitBudget.isZero() || waitBudget.isNegative()) {
            log.info("Skip auto world visual bible sync due to step deadline budget projectId={} chapterId={}",
                    projectId, chapterId);
            return false;
        }
        PromptDraftService.Result accepted;
        try {
            accepted = promptDrafts.startAutoWorldVisualBible(projectId, userId, chapterId, parentRunId);
        } catch (RuntimeException exception) {
            log.warn("Auto world visual bible start skipped projectId={} chapterId={} reason={}",
                    projectId, chapterId, exception.getMessage());
            return false;
        }
        Instant waitDeadline = Instant.now().plus(waitBudget);
        PromptDraftService.Result current = accepted;
        while (!current.status().isTerminal()) {
            long remainingMillis = Duration.between(Instant.now(), waitDeadline).toMillis();
            if (remainingMillis <= 0L) {
                log.info("Auto world visual bible sync wait reached; runId={} will finish and auto-apply in background projectId={}",
                        accepted.runId(), projectId);
                return false;
            }
            long sleepMillis = Math.min(PromptDraftConstants.DIRECTOR_SYNC_POLL_INTERVAL_MILLIS, remainingMillis);
            try {
                Thread.sleep(sleepMillis);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
            try {
                current = promptDrafts.find(projectId, userId, accepted.runId());
            } catch (RuntimeException exception) {
                log.warn("Auto world visual bible poll failed projectId={} runId={} reason={}",
                        projectId, accepted.runId(), exception.getMessage());
                return false;
            }
        }
        if (current.status() == CreativeRunStatus.COMPLETED && StringUtils.hasText(current.value())) {
            return worldVisualBibleService.applyRunIfApplicable(projectId, userId, current.runId());
        }
        log.warn("Auto world visual bible ended without result projectId={} runId={} status={} error={}",
                projectId, current.runId(), current.status(), current.errorMessage());
        return false;
    }

    /** 计算同步等待预算，始终严格受限于圣经同步等待上限与外层步骤截止余量。 */
    private static Duration remainingBudget(Instant stepDeadline) {
        Duration configured = WorldVisualBibleConstants.AUTO_WORLD_BIBLE_SYNC_WAIT_TIMEOUT;
        if (stepDeadline == null) {
            return configured;
        }
        Duration remaining = Duration.between(Instant.now(), stepDeadline)
                .minus(WorldVisualBibleConstants.AUTO_WORLD_BIBLE_DEADLINE_MARGIN);
        if (remaining.isZero() || remaining.isNegative()) {
            return Duration.ZERO;
        }
        return remaining.compareTo(configured) < 0 ? remaining : configured;
    }
}
