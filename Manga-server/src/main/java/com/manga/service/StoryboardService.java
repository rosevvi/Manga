package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.ProjectTurnKind;
import com.manga.dto.*;
import com.manga.entity.StoryboardWork;
import com.manga.service.storyboard.PerformanceDirector;
import com.manga.service.storyboard.StoryboardPlanner;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.manga.common.enums.StoryStatus.PENDING;
import static org.springframework.util.StringUtils.hasText;

@Service
@RequiredArgsConstructor
public class StoryboardService {
    private final StoryboardWorkspace workspace;
    private final ProjectRevisionService revisions;
    private final StoryboardPlanner planner;
    private final PerformanceDirector director;
    private final ProjectTimeline timeline;
    private final ChangeSetCodec codec;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public BoardView read(long projectId, long chapterId, long userId) {
        return workspace.read(projectId, chapterId, userId);
    }

    @Transactional
    public BoardView plan(long projectId, long chapterId, long userId, BoardPlanEdit edit) {
        var story = workspace.writable(projectId, chapterId, userId);
        var work = workspace.editable(story, edit.expectedVersion(), true);
        var job = new BoardJob(story.getVersion(), edit.feedback(), List.of());
        work.setCurrentBeatId(null);
        String action = work.getPlanJson() == null ? "规划整章分镜" : "重新规划整章分镜";
        return queue(work, job, ProjectTurnKind.STORYBOARD, action);
    }

    @Transactional
    public BoardView direct(long projectId, long chapterId, long userId, DirectionRequest request) {
        var story = workspace.writable(projectId, chapterId, userId);
        var work = workspace.editable(story, request.expectedVersion(), false);
        var sequence = new BoardSequence(workspace.plan(work), workspace.scripts(work));
        var job = sequence.direction(story.getVersion(), request);
        var groups = job.groups();
        var first = groups.getFirst().beatIds();
        String action = groups.size() == 1 ? "生成「" + sequence.title(first) + "」的导演脚本"
                : "将 %d 段分为 %d 条导演脚本".formatted(groups.stream().mapToInt(g -> g.beatIds().size()).sum(), groups.size());
        work.setCompleted(0);
        work.setTotal(groups.size());
        work.setCurrentBeatId(first.getFirst());
        return queue(work, job, ProjectTurnKind.DIRECTION, action);
    }

    private BoardView queue(StoryboardWork work, BoardJob job, ProjectTurnKind kind, String action) {
        var chapter = revisions.chapter(work.getProjectId(), work.getChapterId());
        String message = "《" + chapter.getTitle() + "》" + action;
        if (hasText(job.feedback())) message += "\n" + job.feedback().strip();
        long turn = timeline.submit(work.getProjectId(), work.getOwnerId(), kind, message);
        var pending = new StoryStage(PENDING, null, null, null, null);
        timeline.stage(turn, work.getChapterId(), chapter.getTitle(), job.agent(), pending, null);
        work.setJobJson(codec.write(job));
        work.setTurnId(turn);
        if (kind == ProjectTurnKind.STORYBOARD) work.setPlanningLog(codec.write(pending));
        else work.setDirectingLog(codec.write(pending));
        workspace.save(work);
        events.publishEvent(new BoardQueued(work.getChapterId(), turn));
        return workspace.read(work.getProjectId(), work.getChapterId(), work.getOwnerId());
    }

    @Transactional
    public BoardView editPlan(long projectId, long chapterId, long userId, BoardPlanEdit edit) {
        var story = workspace.writable(projectId, chapterId, userId);
        var work = workspace.editable(story, edit.expectedVersion(), false);
        var updated = planner.validate(workspace.source(work), edit.plan());
        var sequence = new BoardSequence(workspace.plan(work), workspace.scripts(work));
        sequence.revise(updated);
        work.setPlanJson(codec.write(updated));
        return saveEdit(work, sequence, ProjectTurnKind.STORYBOARD, "调整分镜", "已保存分镜规划");
    }

    @Transactional
    public BoardView editScript(long projectId, long chapterId, long userId, DirectorScriptEdit edit) {
        var story = workspace.writable(projectId, chapterId, userId);
        var work = workspace.editable(story, edit.expectedVersion(), false);
        var sequence = new BoardSequence(workspace.plan(work), workspace.scripts(work));
        var script = sequence.edit(edit.script());
        director.validate(script);
        sequence.publish(script);
        String title = sequence.title(script.beatIds());
        return saveEdit(work, sequence, ProjectTurnKind.DIRECTION, "修改「" + title + "」的导演脚本", "已保存脚本与结尾状态");
    }

    private BoardView saveEdit(StoryboardWork work, BoardSequence sequence, ProjectTurnKind kind, String action, String result) {
        var title = workspace.source(work).chapterTitle();
        long turn = timeline.submit(work.getProjectId(), work.getOwnerId(), kind, "《" + title + "》" + action);
        timeline.note(turn, work.getChapterId(), title, "分镜工作台", result);
        workspace.scripts(work, sequence);
        work.setDirectingLog(null);
        work.setCurrentBeatId(null);
        work.setCompleted(0);
        work.setTotal(0);
        workspace.save(work);
        return workspace.read(work.getProjectId(), work.getChapterId(), work.getOwnerId());
    }
}
