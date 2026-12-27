package com.manga.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.profile.AgentProfileKey;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProductionScript;
import com.manga.dto.StoryAnalysis;
import com.manga.dto.StoryStage;
import com.manga.entity.StoryChapter;
import com.manga.mapper.StoryChapterMapper;
import com.manga.mapper.StoryOverviewMapper;
import com.manga.mapper.StudioMapper;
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
import java.util.Objects;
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
    private final StoryChapterMapper chapters;
    private final StoryOverviewMapper overviews;
    private final StoryOverviewService overview;
    private final ProjectRevisionService revisions;
    private final ProjectService projects;
    private final StudioMapper studio;
    private final ScriptEditor editor;
    private final StoryAgentClient agents;
    private final ChangeSetCodec codec;
    private final TransactionTemplate transactions;
    private final ApplicationEventPublisher events;

    @EventListener(ApplicationReadyEvent.class)
    public void resumeQueued() {
        // 已发出的请求无法确认是否计费，标为中断供用户重试。
        chapters.interruptRunning();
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
        try {
            var request = agents.prepare(key, work.getOwnerId());
            model = request.model();
            stage(work, analyzing, new StoryStage(RUNNING, model, started, null, null));
            if (chapters.advance(work) == 0) return false;
            work.setVersion(work.getVersion() + 1);
            generate(work, prefix, request, analyzing, started);
        } catch (RuntimeException ex) {
            var current = chapters.selectById(work.getChapterId());
            if (current == null || !current.getVersion().equals(work.getVersion())) return false;
            String reason = ex instanceof BusinessException ? ex.getMessage() : "模型结果不符合剧本结构，请重试";
            log.warn("Story stage failed chapter={} profile={} cause={}", work.getChapterId(), key, ex.getClass().getSimpleName());
            stage(current, analyzing, new StoryStage(FAILED, model, started, LocalDateTime.now(), reason));
            chapters.advance(current);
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
        var adaptation = codec.tree(Objects.requireNonNullElse(studio.draft(projectId, "adaptation"), "{}"));
        if (analyzing) {
            boolean research = adaptation.path("backgroundResearch").asBoolean(false) && request.allowsResearch();
            input.put("backgroundResearch", research);
            input.put("previousOverview", previous == null ? null :
                    overview.context(previous.overview(), projectId, prefix.subList(0, prefix.size() - 1)));
            var reply = research ? agents.complete(request, codec.write(input), true) : agents.complete(request, codec.write(input));
            var analysis = parseAnalysis(reply);
            String title = research && hasText(analysis.researchedTitle()) ? analysis.researchedTitle()
                    : previous == null ? null : previous.researchedTitle();
            work.setAnalysisJson(codec.write(new StoryAnalysis(analysis.overview(), analysis.summary(), analysis.ending(), title)));
            stage(work, true, new StoryStage(COMPLETED, request.model(), started, LocalDateTime.now(), null));
            transactions.executeWithoutResult(tx -> {
                workspace.advance(work);
                overviews.touch(projectId);
            });
            return;
        }
        var existing = workspace.edition(work);
        var previousScript = workspace.current(work, existing) ? workspace.script(existing) : null;
        String mode = adaptation.path("mode").asText("CINEMATIC");
        input.put("overview", overview.context(workspace.analysis(work).overview(), projectId, prefix));
        input.put("mode", mode);
        input.put("instruction", adaptation.path("instruction").asText(""));
        input.put("existingScript", previousScript);
        input.put("feedback", work.getFeedback());
        var result = agents.complete(request, codec.write(input));
        var script = editor.normalize(codec.read(result.toString(), ProductionScript.class), previousScript,
                chapter.getRawContent(), false, "FAITHFUL".equals(mode));
        stage(work, false, new StoryStage(COMPLETED, request.model(), started, LocalDateTime.now(), null));
        transactions.executeWithoutResult(tx -> workspace.publish(work, script, chapter.getRawContent(), request));
    }

    private StoryAnalysis parseAnalysis(JsonNode result) {
        var analysis = codec.read(result.toString(), StoryAnalysis.class);
        var facts = analysis.overview();
        if (facts == null || !hasText(analysis.summary()) || !hasText(analysis.ending()) ||
                Stream.of(facts.story(), facts.world(), facts.plot(), facts.characters(), facts.clues())
                        .anyMatch(text -> !hasText(text))) throw conflict("项目解析缺少概述、章节摘要或结尾状态，请重试");
        return analysis;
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
