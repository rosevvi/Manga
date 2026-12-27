package com.manga.agent.application;

import com.manga.agent.api.CreativeManualRunPage;
import com.manga.entity.CreativeRun;
import com.manga.repository.CreativeRunRepository;
import com.manga.service.ProjectService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

/** 按认证用户和项目找回顶层手动创作任务，不依赖浏览器缓存。 */
@Service
@RequiredArgsConstructor
public class CreativeManualRunQueryService {
    /** 单页上限，额外读取一条判断是否还有更早任务。 */
    private static final int PAGE_SIZE = 25;
    private final ProjectService projects;
    private final CreativeRunRepository runs;

    /** 验证所有者后返回任务历史页和活动任务，分页不会遗漏更早的未决审批。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CreativeManualRunPage list(long userId, Long projectId, Long beforeId) {
        if (Objects.nonNull(projectId)) projects.requireOwnedProject(projectId, userId);
        List<CreativeRun> rows = runs.findManual(userId, projectId, beforeId, PAGE_SIZE + 1);
        List<CreativeRun> page = rows.stream().limit(PAGE_SIZE).toList();
        CreativeRun activeRun = runs.findActiveManual(userId, projectId).orElse(null);
        return new CreativeManualRunPage(
                page.stream().map(this::item).toList(),
                rows.size() > PAGE_SIZE ? page.getLast().getId() : null,
                activeRun == null ? null : item(activeRun));
    }

    /** 查询助手对话和页面任务的后台运行状态。 */
    @Transactional(readOnly = true)
    public boolean hasRunningTask(long userId) { return runs.hasRunningTask(userId); }

    /** 只公开选择任务所需的稳定字段。 */
    private CreativeManualRunPage.Item item(CreativeRun run) {
        return new CreativeManualRunPage.Item(
                run.getId(),
                run.getRunId(),
                run.getOperationType(),
                run.getTargetId(),
                run.getStatus(),
                run.getCreatedAt(),
                run.getProjectId());
    }
}
