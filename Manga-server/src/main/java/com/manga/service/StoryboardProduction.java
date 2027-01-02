package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.exception.BusinessException;
import com.manga.dto.StoryStage;
import com.manga.entity.StoryChapter;
import com.manga.entity.StoryboardWork;
import com.manga.mapper.StoryboardMapper;
import com.manga.service.storyboard.PerformanceDirector;
import com.manga.service.storyboard.StoryboardPlanner;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;

import static com.manga.agent.profile.AgentProfileKey.STORYBOARD_PLANNER;
import static com.manga.common.enums.StoryStatus.*;
import static com.manga.common.exception.BusinessException.conflict;

/** 模型请求在事务外执行，逐组发布，失败时保留已完成的脚本。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StoryboardProduction {
    private final StoryboardMapper boards;
    private final StoryboardWorkspace workspace;
    private final StoryWorkspace stories;
    private final StoryboardPlanner planner;
    private final PerformanceDirector director;
    private final StoryAgentClient agents;
    private final ProjectTimeline timeline;
    private final ChangeSetCodec codec;
    private final TransactionTemplate transactions;
    private final ApplicationEventPublisher events;

    @EventListener(ApplicationReadyEvent.class)
    public void resumeQueued() {
        for (var work : boards.active()) {
            var job = codec.read(work.getJobJson(), BoardJob.class);
            var stage = stage(work, job);
            if (stage.status() == PENDING) events.publishEvent(new BoardQueued(work.getChapterId(), work.getTurnId()));
            else fail(work, job, stage, "服务中断，请确认后重试");
        }
    }

    @Async
    @TransactionalEventListener(fallbackExecution = true)
    public void queued(BoardQueued event) {
        var work = boards.selectById(event.chapterId());
        if (work == null || work.getJobJson() == null || work.getTurnId() != event.turnId()) return;
        var job = codec.read(work.getJobJson(), BoardJob.class);
        if (stage(work, job).status() != PENDING) return;
        var started = LocalDateTime.now();
        try {
            var story = current(work, job);
            var request = agents.prepare(job.agent(), work.getOwnerId());
            var running = new StoryStage(RUNNING, request.model(), started, null, null);
            if (job.agent() == STORYBOARD_PLANNER) {
                checkpoint(work, job, running, "按制作稿梳理场次、剧情段和对白");
                plan(work, job, story, request, running);
            } else {
                direct(work, job, request, running);
            }
        } catch (RuntimeException error) {
            var saved = boards.selectById(event.chapterId());
            if (saved == null || saved.getJobJson() == null || saved.getTurnId() != event.turnId()
                    || saved.getVersion() != work.getVersion()) return;
            String reason = error instanceof BusinessException ? error.getMessage() : "未能完成制作，请检查模型输出后重试";
            log.warn("Storyboard stage failed chapter={} profile={} cause={}", event.chapterId(), job.agent(), error.getClass().getSimpleName());
            fail(saved, job, stage(saved, job), reason);
        }
    }

    private StoryChapter current(StoryboardWork work, BoardJob job) {
        var story = stories.require(work.getChapterId());
        if (story.getVersion() != job.storyVersion()) throw conflict("制作稿已变更，请重新规划分镜");
        return story;
    }

    private void plan(StoryboardWork work, BoardJob job, StoryChapter story, StoryAgentRequest request, StoryStage running) {
        var source = workspace.snapshot(story);
        request.thoughts = timeline.thoughts(work.getTurnId(), work.getChapterId(), job.agent().code(), null);
        request.output = timeline.output(work.getTurnId(), 1, "剧本分镜");
        var plan = planner.plan(request, source, job.feedback());
        work.setStoryVersion(job.storyVersion());
        work.setSourceRevision(story.getSourceRevision());
        work.setEditionId(source.original() ? null : story.getEditionId());
        work.setSourceJson(codec.write(source));
        work.setPlanJson(codec.write(plan));
        work.setScriptsJson(null);
        work.setDirectingLog(null);
        work.setCurrentBeatId(null);
        work.setCompleted(0);
        work.setTotal(0);
        int count = plan.scenes().stream().mapToInt(scene -> scene.beats().size()).sum();
        work.setBeatCount(count);
        work.setScriptCount(0);
        String result = "已规划 %d 场、%d 段。%s".formatted(plan.scenes().size(), count, plan.chapterSummary());
        checkpoint(work, job, completed(running), result);
    }

    private void direct(StoryboardWork work, BoardJob job, StoryAgentRequest request, StoryStage running) {
        var source = workspace.source(work);
        var sequence = new BoardSequence(workspace.plan(work), workspace.scripts(work));
        for (var group : job.groups()) {
            var beats = group.beatIds().stream().map(sequence::beat).toList();
            String id = group.beatIds().getFirst();
            String title = sequence.title(group.beatIds());
            work.setCurrentBeatId(id);
            if (work.getCompleted() == 0) checkpoint(work, job, running, "正在导演「" + title + "」");
            request.thoughts = timeline.thoughts(work.getTurnId(), work.getChapterId(), job.agent().code(), title);
            request.output = timeline.output(work.getTurnId(), work.getCompleted() + 1, title);
            var script = director.direct(request, source, sequence.scenes(group.beatIds()), beats, sequence.previous(beats.getFirst()),
                    group.artifactIds(), job.feedback());
            sequence.publish(script);
            workspace.scripts(work, sequence);
            work.setCompleted(work.getCompleted() + 1);
            if (work.getCompleted() == work.getTotal()) {
                work.setCurrentBeatId(null);
                checkpoint(work, job, completed(running), "已生成 " + work.getTotal() + " 条导演脚本");
            } else {
                var next = job.groups().get(work.getCompleted()).beatIds();
                work.setCurrentBeatId(next.getFirst());
                String message = "已完成 %d/%d 条，正在导演「%s」".formatted(work.getCompleted(), work.getTotal(), sequence.title(next));
                checkpoint(work, job, running, message);
            }
        }
    }

    private StoryStage stage(StoryboardWork work, BoardJob job) {
        return workspace.stage(job.agent() == STORYBOARD_PLANNER ? work.getPlanningLog() : work.getDirectingLog());
    }

    private StoryStage completed(StoryStage running) {
        return new StoryStage(COMPLETED, running.model(), running.startedAt(), LocalDateTime.now(), null);
    }

    private void fail(StoryboardWork work, BoardJob job, StoryStage stage, String reason) {
        var failed = new StoryStage(FAILED, stage.model(), stage.startedAt(), LocalDateTime.now(), reason);
        String summary = job.agent() == STORYBOARD_PLANNER ? null :
                "本次已完成 %d/%d 条，已完成的脚本可继续使用".formatted(work.getCompleted(), work.getTotal());
        checkpoint(work, job, failed, summary);
    }

    private void checkpoint(StoryboardWork work, BoardJob job, StoryStage stage, String summary) {
        transactions.executeWithoutResult(tx -> {
            if (stage.status() != FAILED) current(work, job);
            if (stage.status() != RUNNING) work.setJobJson(null);
            if (job.agent() == STORYBOARD_PLANNER) work.setPlanningLog(codec.write(stage));
            else work.setDirectingLog(codec.write(stage));
            workspace.save(work);
            timeline.stage(work.getTurnId(), work.getChapterId(), null, job.agent(), stage, summary);
        });
    }
}
