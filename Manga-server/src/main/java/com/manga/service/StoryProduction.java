package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.application.RunAdmissionService;
import com.manga.agent.application.StartCreativeRunCommand;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProductionScript;
import com.manga.dto.StoryAnalysis;
import com.manga.dto.StoryStage;
import com.manga.entity.StoryChapter;
import com.manga.mapper.StoryChapterMapper;
import com.manga.mapper.StoryOverviewMapper;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Stream;

import static com.manga.common.enums.StoryStatus.*;
import static com.manga.common.exception.BusinessException.conflict;
import static org.springframework.util.StringUtils.hasText;

/** 按章节顺序推进项目概述，再为该章编剧。模型调用不占用数据库事务。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StoryProduction {
    private final StoryWorkspace workspace;
    private final ProjectTimeline timeline;
    private final RunAdmissionService admission;
    private final StoryChapterMapper chapters;
    private final StoryOverviewMapper overviews;
    private final StoryOverviewService overview;
    private final ProjectRevisionService revisions;
    private final ProjectService projects;
    private final ScriptEditor editor;
    private final StoryAgentClient agents;
    private final ChangeSetCodec codec;
    private final TransactionTemplate transactions;
    private final ApplicationEventPublisher events;

    @EventListener(ApplicationReadyEvent.class)
    public void resumeQueued() {
        // 已发出的请求无法确认是否计费，标为中断供用户重试。
        for (var work : chapters.running()) {
            boolean analyzing = work.getAnalysisStatus() == RUNNING;
            var previous = workspace.stage(RUNNING, analyzing ? work.getAnalysisLog() : work.getWritingLog());
            advanceStage(work, analyzing, new StoryStage(FAILED, previous.model(), previous.startedAt(),
                    LocalDateTime.now(), "服务中断，请重试"));
        }
        for (long id : chapters.pendingProjects()) events.publishEvent(new StoryQueued(id));
    }

    @Async
    @TransactionalEventListener(fallbackExecution = true)
    public void queued(StoryQueued event) {
        process(event.projectId());
    }

    public void process(long projectId) {
        while (true) {
            var rows = chapters.progress(projectId);
            int i = 0;
            while (i < rows.size() && rows.get(i).getAnalysisStatus() == COMPLETED
                    && rows.get(i).getWritingStatus() != PENDING && rows.get(i).getWritingStatus() != RUNNING) i++;
            if (i == rows.size()) return;
            var row = rows.get(i);
            boolean analyzing = row.getAnalysisStatus() == PENDING;
            if (!analyzing && (row.getAnalysisStatus() != COMPLETED || row.getWritingStatus() != PENDING)) return;
            var work = chapters.selectById(row.getChapterId());
            if (work == null || !work.getVersion().equals(row.getVersion())) return;
            if (!execute(work, analyzing, rows.subList(0, i + 1))) return;
        }
    }

    private boolean execute(StoryChapter work, boolean analyzing, List<StoryChapter> prefix) {
        var key = analyzing ? AgentProfileKey.STORY_ANALYST : AgentProfileKey.SCREENWRITER;
        var started = LocalDateTime.now();
        String model = null;
        long expectedVersion = work.getVersion();
        try {
            var request = agents.prepare(key, work.getOwnerId());
            model = request.model();
            if (!advanceStage(work, analyzing, new StoryStage(RUNNING, model, started, null, null))) return false;
            expectedVersion++;
            work.setVersion(expectedVersion);
            request.thoughts = timeline.thoughts(work.getTurnId(), work.getChapterId(), key.code(), null);
            generate(work, prefix, request, analyzing, started);
        } catch (RuntimeException ex) {
            var current = chapters.selectById(work.getChapterId());
            if (current == null || current.getVersion() != expectedVersion) return false;
            String reason = ex instanceof BusinessException ? ex.getMessage() : "模型结果不符合剧本结构，请重试";
            log.warn("Story stage failed chapter={} profile={} cause={}", work.getChapterId(), key, ex.getClass().getSimpleName());
            advanceStage(current, analyzing, new StoryStage(FAILED, model, started, LocalDateTime.now(), reason));
            return !analyzing;
        }
        return true;
    }

    private void generate(StoryChapter work, List<StoryChapter> prefix, StoryAgentRequest request,
                          boolean analyzing, LocalDateTime started) {
        long projectId = work.getProjectId();
        var project = projects.requireOwnedProject(projectId, work.getOwnerId());
        var chapter = revisions.chapter(projectId, work.getChapterId());
        var previous = prefix.size() == 1 ? null :
                workspace.analysis(workspace.require(prefix.get(prefix.size() - 2).getChapterId()));
        var input = new LinkedHashMap<String, Object>();
        input.put("projectName", project.getName());
        input.put("chapterTitle", chapter.getTitle());
        input.put("rawContent", chapter.getRawContent());
        input.put("previousEnding", previous == null ? "" : previous.ending());
        if (analyzing) {
            boolean research = request.allowsResearch();
            input.put("backgroundResearch", research);
            input.put("previousOverview", previous == null ? null :
                    overview.context(previous.overview(), projectId, prefix.subList(0, prefix.size() - 1)));
            var reply = research ? agents.complete(request, codec.write(input), true) : agents.complete(request, codec.write(input));
            var analysis = parseAnalysis(reply);
            String title = research && hasText(analysis.researchedTitle()) ? analysis.researchedTitle()
                    : previous == null ? null : previous.researchedTitle();
            work.setAnalysisJson(codec.write(new StoryAnalysis(analysis.overview(), analysis.summary(), analysis.ending(), title)));
            var completed = new StoryStage(COMPLETED, request.model(), started, LocalDateTime.now(), null);
            stage(work, true, completed);
            transactions.executeWithoutResult(tx -> {
                workspace.advance(work);
                overviews.touch(projectId);
                timeline.stage(work.getTurnId(), work.getChapterId(), chapter.getTitle(), AgentProfileKey.STORY_ANALYST,
                        completed, analysis.summary());
            });
            return;
        }
        var existing = workspace.edition(work);
        var previousScript = workspace.current(work, existing) ? workspace.script(existing) : null;
        input.put("overview", overview.context(workspace.analysis(work).overview(), projectId, prefix));
        input.put("existingScript", previousScript);
        input.put("feedback", work.getFeedback());
        var result = agents.complete(request, codec.write(input));
        var script = editor.normalize(codec.read(result.toString(), ProductionScript.class), previousScript,
                chapter.getRawContent(), false);
        var completed = new StoryStage(COMPLETED, request.model(), started, LocalDateTime.now(), null);
        stage(work, false, completed);
        transactions.executeWithoutResult(tx -> {
            workspace.publish(work, script, chapter.getRawContent(), request);
            timeline.stage(work.getTurnId(), work.getChapterId(), chapter.getTitle(), AgentProfileKey.SCREENWRITER,
                    completed, "已完成 " + script.scenes().size() + " 场戏。" + script.synopsis());
            // 首稿与识别任务一起提交。用户后续改稿时可自行选择重新识别。
            if (existing == null) {
                admission.admitChapterAssets(StartCreativeRunCommand.manual(work.getOwnerId(),
                        "production-assets-" + work.getChapterId() + "-" + work.getVersion(), projectId,
                        CreativeOperationType.EXTRACT_CHAPTER_ASSETS,
                        new CreativeResourceReference(CreativeResourceType.CHAPTER, work.getChapterId()),
                        AgentPermissionPolicy.AUTOMATION, "识别本章制作稿中的资产，并补充视觉设定。"), work.getTurnId());
            }
        });
    }

    private StoryAnalysis parseAnalysis(JsonNode result) {
        var analysis = codec.read(result.toString(), StoryAnalysis.class);
        var facts = analysis.overview();
        if (facts == null || !hasText(analysis.summary()) || !hasText(analysis.ending()) ||
                Stream.of(facts.story(), facts.world(), facts.plot(), facts.characters(), facts.clues())
                        .anyMatch(text -> !hasText(text))) throw conflict("项目解析缺少概述、章节摘要或结尾状态，请重试");
        return analysis;
    }

    /** 开始或中断制作时，只有当前版本才能更新该轮项目消息。 */
    private boolean advanceStage(StoryChapter work, boolean analyzing, StoryStage info) {
        stage(work, analyzing, info);
        return Boolean.TRUE.equals(transactions.execute(tx -> {
            if (chapters.advance(work) == 0) return false;
            var key = analyzing ? AgentProfileKey.STORY_ANALYST : AgentProfileKey.SCREENWRITER;
            timeline.stage(work.getTurnId(), work.getChapterId(), null, key, info, null);
            if (analyzing && info.status() == FAILED) {
                timeline.stop(work.getTurnId(), work.getChapterId(), "解析未完成，暂不编剧");
            }
            return true;
        }));
    }

    private void stage(StoryChapter work, boolean analyzing, StoryStage info) {
        if (analyzing) {
            work.setAnalysisStatus(info.status());
            work.setAnalysisLog(codec.write(info));
        } else {
            work.setWritingStatus(info.status());
            work.setWritingLog(codec.write(info));
        }
    }
}
