package com.manga.service;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.StoryStatus;
import com.manga.dto.ProductionScript;
import com.manga.dto.StoryAnalysis;
import com.manga.dto.StoryStage;
import com.manga.entity.ScriptEdition;
import com.manga.entity.StoryChapter;
import com.manga.mapper.ScriptEditionMapper;
import com.manga.mapper.StoryChapterMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Objects;

import static com.manga.common.exception.BusinessException.conflict;

/** 制作任务和用户编辑共用版本检查，旧请求无法覆盖新稿。 */
@Component
@RequiredArgsConstructor
public class StoryWorkspace {
    private final StoryChapterMapper chapters;
    private final ScriptEditionMapper editions;
    private final ChangeSetCodec codec;

    StoryChapter require(long chapterId) {
        var work = chapters.selectById(chapterId);
        if (work == null) throw conflict("章节尚未登记制作任务");
        return work;
    }

    void advance(StoryChapter work) {
        if (chapters.advance(work) == 0) throw conflict("章节已更新，请刷新后重试");
        work.setVersion(work.getVersion() + 1);
    }

    StoryAnalysis analysis(StoryChapter work) {
        return work == null || work.getAnalysisJson() == null ? null
                : codec.read(work.getAnalysisJson(), StoryAnalysis.class);
    }

    ScriptEdition edition(StoryChapter work) {
        return work.getEditionId() == null ? null : editions.selectById(work.getEditionId());
    }

    ProductionScript script(ScriptEdition edition) {
        return edition == null ? null : codec.read(edition.getScriptJson(), ProductionScript.class);
    }

    void publish(StoryChapter work, ProductionScript script, String source, StoryAgentRequest request) {
        publish(work, script, source, request, null);
    }

    void publish(StoryChapter work, ProductionScript script, String source, StoryAgentRequest request, Long restoredFrom) {
        var previous = edition(work);
        var edition = new ScriptEdition();
        edition.setEditionNumber(previous == null ? 1 : previous.getEditionNumber() + 1);
        edition.setRestoredFrom(restoredFrom);
        edition.setChapterId(work.getChapterId());
        edition.setSourceRevision(work.getSourceRevision());
        edition.setRawContent(source);
        edition.setScriptJson(codec.write(script));
        edition.setParentId(work.getEditionId());
        edition.setEdited(request == null);
        if (request != null) {
            edition.setProfileVersion(request.profileVersion());
            edition.setModel(request.model());
        }
        editions.insert(edition);
        work.setEditionId(edition.getId());
        work.setSceneCount(script.scenes().size());
        work.setCurrentSynopsis(script.synopsis());
        work.setProductionMode("OPTIMIZED");
        work.setWritingStatus(StoryStatus.COMPLETED);
        work.setFeedback(null);
        advance(work);
    }

    boolean current(StoryChapter work, ScriptEdition edition) {
        return edition != null && Objects.equals(edition.getSourceRevision(), work.getSourceRevision());
    }

    boolean ready(StoryChapter work) {
        return "ORIGINAL".equals(work.getProductionMode()) ||
                ("OPTIMIZED".equals(work.getProductionMode()) && work.getWritingStatus() == StoryStatus.COMPLETED);
    }

    StoryStage stage(StoryStatus status, String log) {
        if (log == null) return new StoryStage(status, null, null, null, null);
        var info = codec.read(log, StoryStage.class);
        if (status == StoryStatus.FAILED && info.status() == StoryStatus.RUNNING) {
            return new StoryStage(status, info.model(), info.startedAt(), null, "服务中断，请重试");
        }
        return new StoryStage(status, info.model(), info.startedAt(), info.finishedAt(), info.error());
    }
}
