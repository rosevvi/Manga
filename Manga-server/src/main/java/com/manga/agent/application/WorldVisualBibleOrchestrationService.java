package com.manga.agent.application;

import com.manga.agent.prompt.PromptDraftService;
import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.service.WorldVisualBibleService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * 编排章节资产提取后的《世界美术圣经》自动生成与增量更新任务。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class WorldVisualBibleOrchestrationService {

    private static final String TASK_LABEL = "world-visual-bible";

    private final PromptDraftService promptDrafts;
    private final WorldVisualBibleService worldVisualBibleService;
    private final PromptDraftSyncWaiter syncWaiter;

    /**
     * 当项目尚未建立圣经或本章新增了资产时，提交圣经更新子任务并在有界窗口内同步等待落库确认。
     *
     * @param projectId 项目主键
     * @param chapterId 触发提取的章节主键
     * @param userId 发起用户主键
     * @param hasNewlyCreatedAssets 本章是否新建了项目资产
     * @param stepDeadline 外层步骤截止时刻（可为空）
     * @param parentRunId 父任务运行标识（可为空）
     * @return 是否在同步等待窗口内确认落库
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
        Duration waitBudget = syncWaiter.remainingBudget(
                stepDeadline,
                WorldVisualBibleConstants.AUTO_WORLD_BIBLE_SYNC_WAIT_TIMEOUT,
                WorldVisualBibleConstants.AUTO_WORLD_BIBLE_DEADLINE_MARGIN);
        if (waitBudget.isZero() || waitBudget.isNegative()) {
            log.info("Skip auto world visual bible sync due to step deadline budget projectId={} chapterId={}",
                    projectId, chapterId);
            return false;
        }
        PromptDraftSyncBatchResult result = syncWaiter.submitAndAwait(
                projectId,
                chapterId,
                userId,
                List.of(chapterId),
                waitBudget,
                TASK_LABEL,
                targetChapterId -> promptDrafts.startAutoWorldVisualBible(projectId, userId, targetChapterId, parentRunId),
                (targetChapterId, completed) -> worldVisualBibleService.applyRunIfApplicable(projectId, userId, completed.runId()));
        return result.anySucceeded();
    }
}
