package com.manga.agent.application;

import com.manga.agent.api.CreativeManualRunPage;
import com.manga.dto.CreativeRunChildSummary;
import com.manga.entity.CreativeRun;
import com.manga.repository.CreativeRunRepository;
import com.manga.service.ProjectService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 按认证用户和项目找回顶层手动创作任务及下挂子任务摘要，不依赖浏览器缓存。 */
@Service
@RequiredArgsConstructor
public class CreativeManualRunQueryService {
    /** 单页上限，额外读取一条判断是否还有更早任务。 */
    private static final int PAGE_SIZE = 25;
    private final ProjectService projects;
    private final CreativeRunRepository runs;

    /** 验证所有者后返回顶层历史页、活动任务及其下挂子任务计数；分页不会遗漏更早的未决审批。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CreativeManualRunPage list(long userId, Long projectId, Long beforeId) {
        if (Objects.nonNull(projectId)) projects.requireOwnedProject(projectId, userId);
        List<CreativeRun> rows = runs.findManual(userId, projectId, beforeId, PAGE_SIZE + 1);
        List<CreativeRun> page = rows.stream().limit(PAGE_SIZE).toList();
        CreativeRun activeRun = runs.findActiveManual(userId, projectId).orElse(null);
        List<String> parentIds = new ArrayList<>(page.size() + 1);
        page.forEach(run -> parentIds.add(run.getRunId()));
        if (activeRun != null && !parentIds.contains(activeRun.getRunId())) {
            parentIds.add(activeRun.getRunId());
        }
        Map<String, CreativeRunChildSummary> childSummaries = runs.countChildrenByParentIds(parentIds, userId).stream()
                .collect(Collectors.toMap(CreativeRunChildSummary::parentRunId, Function.identity()));
        return new CreativeManualRunPage(
                page.stream().map(run -> item(run, childSummaries.get(run.getRunId()))).toList(),
                rows.size() > PAGE_SIZE ? page.getLast().getId() : null,
                activeRun == null ? null : item(activeRun, childSummaries.get(activeRun.getRunId())));
    }

    /** 查询助手对话和页面任务的后台运行状态。 */
    @Transactional(readOnly = true)
    public boolean hasRunningTask(long userId) { return runs.hasRunningTask(userId); }

    /** 只公开选择任务所需的稳定字段及下挂子任务摘要。 */
    private CreativeManualRunPage.Item item(CreativeRun run, CreativeRunChildSummary summary) {
        Integer total = summary != null && summary.totalCount() > 0 ? summary.totalCount() : null;
        Integer active = summary != null && summary.activeCount() > 0 ? summary.activeCount() : null;
        return new CreativeManualRunPage.Item(
                run.getId(),
                run.getRunId(),
                run.getOperationType(),
                run.getTargetId(),
                run.getStatus(),
                run.getCreatedAt(),
                run.getProjectId(),
                run.getTargetLabel(),
                total,
                active);
    }
}
