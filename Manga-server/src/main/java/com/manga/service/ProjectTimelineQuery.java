package com.manga.service;

import com.manga.agent.api.CreativeConversationHistory;
import com.manga.agent.application.CreativeConversationService;
import com.manga.agent.config.CreativeMemoryProperties;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.common.enums.TaskStatus;
import com.manga.dto.BoardOutput;
import com.manga.dto.ProjectTimelinePage;
import com.manga.entity.CreativeRun;
import com.manga.entity.MangaTask;
import com.manga.entity.ProjectModelThought;
import com.manga.entity.ProjectTurn;
import com.manga.entity.ProjectTurnStage;
import com.manga.mapper.ProjectTurnMapper;
import com.manga.mapper.ProjectTurnStageMapper;
import com.manga.repository.CreativeRunRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 按用户提交分页，整轮展示。导入、创作任务的实际状态仍由各自执行器维护。 */
@Service
@RequiredArgsConstructor
public class ProjectTimelineQuery {
    private final ProjectService projects;
    private final ProjectTurnMapper turns;
    private final ProjectTurnStageMapper stages;
    private final CreativeConversationService conversations;
    private final CreativeRunRepository runs;
    private final CreativeMemoryProperties memory;

    @Transactional(readOnly = true)
    public List<ProjectModelThought> thoughts(long projectId, long userId, long turnId) {
        return ownsTurn(projectId, userId, turnId) ? stages.thoughts(turnId) : List.of();
    }

    @Transactional(readOnly = true)
    public List<BoardOutput> outputs(long projectId, long userId, long turnId) {
        return ownsTurn(projectId, userId, turnId) ? turns.outputs(turnId) : List.of();
    }

    private boolean ownsTurn(long projectId, long userId, long turnId) {
        projects.requireAccessibleProject(projectId, userId);
        var turn = turns.selectById(turnId);
        return turn != null && turn.getProjectId() == projectId && turn.getUserId() == userId;
    }

    @Transactional(readOnly = true)
    public ProjectTimelinePage read(long projectId, long userId, Long beforeId) {
        projects.requireAccessibleProject(projectId, userId);
        String conversationId = conversations.projectConversationId(userId, projectId);
        var active = conversationId == null ? null : runs.findActiveConversation(conversationId)
                .map(run -> new CreativeConversationHistory.ActiveRun(run.getRunId(), run.getStatus(),
                        Objects.requireNonNullElse(run.getProjectedThroughSequence(), 0L))).orElse(null);
        int limit = memory.historyPageSize();
        var page = turns.page(projectId, userId, beforeId, limit + 1);
        boolean more = page.size() > limit;
        if (more) page.removeLast();
        Collections.reverse(page);
        if (!page.isEmpty()) populate(projectId, userId, page);
        return new ProjectTimelinePage(conversationId, page, more ? page.getFirst().getId() : null, active);
    }

    private void populate(long projectId, long userId, List<ProjectTurn> page) {
        var byId = page.stream().collect(Collectors.toMap(ProjectTurn::getId, Function.identity()));
        var importIds = page.stream().map(ProjectTurn::getTaskId).filter(Objects::nonNull).toList();
        if (!importIds.isEmpty()) {
            var tasks = turns.imports(projectId, userId, importIds).stream()
                    .collect(Collectors.toMap(MangaTask::getId, Function.identity()));
            for (var turn : page) {
                var task = tasks.get(turn.getTaskId());
                if (task != null) turn.getStages().add(importStage(task));
            }
        }
        var runIds = new HashSet<String>();
        for (var turn : page) if (turn.getRunId() != null) runIds.add(turn.getRunId());
        for (var stage : stages.forTurns(byId.keySet())) {
            byId.get(stage.getTurnId()).getStages().add(stage);
            if (stage.getRunId() != null) runIds.add(stage.getRunId());
        }
        Map<String, CreativeRun> linked = runIds.isEmpty() ? Collections.emptyMap() :
                turns.runs(projectId, userId, runIds).stream().collect(Collectors.toMap(CreativeRun::getRunId, Function.identity()));
        var waiting = linked.values().stream().filter(run -> run.getStatus() == CreativeRunStatus.WAITING)
                .map(CreativeRun::getRunId).toList();
        var unconfirmed = waiting.isEmpty() ? List.<String>of() : turns.unconfirmedImageRuns(projectId, userId, waiting);
        for (var turn : page) {
            if (turn.getTaskId() != null) {
                // 文件导入按章节依次落库，异步接手的岗位仍在本章下展示。
                turn.getStages().sort(Comparator.comparing(ProjectTurnStage::getChapterId, Comparator.nullsFirst(Long::compareTo)));
            }
            var ended = new HashSet<String>();
            for (var stage : turn.getStages()) {
                var run = linked.get(stage.getRunId());
                if (run == null || !List.of("RUNNING", "PENDING").contains(stage.getStatus())) continue;
                if ("image".equals(stage.getStageKey())) {
                    stage.setStatus(unconfirmed.contains(run.getRunId()) ? "UNKNOWN" : run.getStatus().name());
                    stage.setStartedAt(run.getStartedAt());
                    stage.setFinishedAt(run.getFinishedAt());
                    stage.setErrorMessage(run.getErrorMessage());
                } else if (run.getStatus().isTerminal()) {
                    // 同一次识别失败时，只标记第一个尚未完成的岗位，其余岗位没有实际执行。
                    if (ended.add(run.getRunId()) && run.getStatus() != CreativeRunStatus.COMPLETED) {
                        stage.setStatus(run.getStatus().name());
                        stage.setFinishedAt(run.getFinishedAt());
                        stage.setErrorMessage(run.getErrorMessage());
                    } else {
                        stage.setStatus("SKIPPED");
                        stage.setSummary(null);
                    }
                }
            }
            var run = linked.get(turn.getRunId());
            if (run != null) {
                turn.setStatus(unconfirmed.contains(run.getRunId()) ? "UNKNOWN" : run.getStatus().name());
                turn.setErrorMessage(run.getErrorMessage());
            } else {
                turn.setStatus(overall(turn.getStages()));
            }
        }
    }

    private String overall(List<ProjectTurnStage> rows) {
        for (var status : List.of("FAILED", "UNKNOWN", "RUNNING", "PENDING", "CANCELLED")) {
            if (rows.stream().anyMatch(row -> status.equals(row.getStatus()))) return status;
        }
        return "COMPLETED";
    }

    private ProjectTurnStage importStage(MangaTask task) {
        var row = new ProjectTurnStage();
        row.setId(-task.getId());
        row.setAgent("剧本导入");
        row.setStatus(switch (task.getStatus()) {
            case PARTIAL_FAILED -> "FAILED";
            case QUEUED -> "PENDING";
            default -> task.getStatus().name();
        });
        row.setStartedAt(task.getStartedAt());
        row.setFinishedAt(task.getFinishedAt());
        row.setErrorMessage(task.getLastError());
        if (task.getTotalUnits() > 0) {
            row.setSummary("已导入 " + task.getCompletedUnits() + "/" + task.getTotalUnits() + " 章");
        } else if (task.getStatus() == TaskStatus.RUNNING) {
            row.setSummary("正在读取章节");
        }
        return row;
    }
}
