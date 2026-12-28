package com.manga.service;

import com.manga.dto.ProductionScript;
import com.manga.dto.ScriptEditionView;
import com.manga.dto.ScreenplayEdit;
import com.manga.entity.ScriptEdition;
import com.manga.mapper.ScriptEditionMapper;
import com.manga.dto.ScriptProductionView;
import com.manga.entity.StoryChapter;
import com.manga.mapper.StoryChapterMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;

import static com.manga.common.enums.StoryStatus.*;
import static com.manga.common.exception.BusinessException.conflict;

@Service
@RequiredArgsConstructor
public class ScreenplayService {
    private final ProjectService projects;
    private final StoryWorkspace workspace;
    private final StoryIntake intake;
    private final StoryChapterMapper chapters;
    private final ScriptEditionMapper editions;
    private final ScriptEditor editor;
    private final ApplicationEventPublisher events;

    @Transactional(readOnly = true)
    public ScriptProductionView read(long projectId, long chapterId, long userId) {
        var project = projects.requireAccessibleProject(projectId, userId);
        var work = workspace.require(chapterId);
        if (work.getProjectId() != projectId) throw conflict("章节不属于当前项目");
        var analysis = workspace.analysis(work);
        var edition = workspace.edition(work);
        var analysisStatus = work.getAnalysisStatus();
        var writingStatus = work.getWritingStatus();
        if (analysisStatus == PENDING && blocked(projectId, chapterId)) analysisStatus = BLOCKED;
        if (writingStatus == PENDING && (analysisStatus == FAILED || analysisStatus == BLOCKED)) writingStatus = BLOCKED;
        return new ScriptProductionView(work.getVersion(), edition == null ? 0 : edition.getEditionNumber(),
                work.getSourceRevision(), work.getProductionMode(),
                workspace.stage(analysisStatus, work.getAnalysisLog()), workspace.stage(writingStatus, work.getWritingLog()),
                analysis == null ? "" : analysis.summary(), workspace.script(edition),
                edition != null && edition.getEdited(), workspace.ready(work), project.getOwnerUserId() == userId,
                analysisStatus == COMPLETED && workspace.current(work, edition));
    }

    @Transactional
    public ScriptProductionView render(long projectId, long chapterId, long userId, ScreenplayEdit edit) {
        var work = editable(projectId, chapterId, userId, edit);
        if (work.getAnalysisStatus() != COMPLETED) {
            if (blocked(projectId, chapterId)) throw conflict("请先处理前面章节中断的项目解析");
            work.setAnalysisStatus(PENDING);
            work.setAnalysisLog(null);
        }
        if (edit.feedback() != null || work.getWritingStatus() != FAILED) work.setFeedback(edit.feedback());
        work.setWritingStatus(PENDING);
        work.setWritingLog(null);
        work.setProductionMode(null);
        intake.render(work);
        workspace.advance(work);
        events.publishEvent(new StoryQueued(projectId));
        return read(projectId, chapterId, userId);
    }

    @Transactional
    public ScriptProductionView original(long projectId, long chapterId, long userId, ScreenplayEdit edit) {
        var work = editable(projectId, chapterId, userId, edit);
        work.setProductionMode("ORIGINAL");
        work.setWritingStatus(SKIPPED);
        work.setWritingLog(null);
        work.setFeedback(null);
        intake.edited(work, "按原文制作", "制作来源已切换为章节原文");
        workspace.advance(work);
        return read(projectId, chapterId, userId);
    }

    @Transactional
    public ScriptProductionView save(long projectId, long chapterId, long userId, ScreenplayEdit edit) {
        var work = editable(projectId, chapterId, userId, edit);
        var edition = workspace.edition(work);
        if (work.getAnalysisStatus() != COMPLETED || !workspace.current(work, edition)) throw conflict("原文已变更，请先更新剧本");
        var previous = workspace.script(edition);
        var current = editor.normalize(edit.script(), previous, edition.getRawContent(), true);
        work.setWritingLog(null);
        work.setFeedback(null);
        if (Objects.equals(current, previous)) {
            work.setProductionMode("OPTIMIZED");
            work.setWritingStatus(COMPLETED);
            intake.edited(work, "使用优化剧本", "已切换到第 " + edition.getEditionNumber() + " 稿");
            workspace.advance(work);
        } else {
            intake.edited(work, "手动编辑剧本", "已保存并使用新稿，共 " + current.scenes().size() + " 场戏");
            workspace.publish(work, current, edition.getRawContent(), null);
        }
        return read(projectId, chapterId, userId);
    }

    @Transactional(readOnly = true)
    public List<ScriptEditionView> history(long projectId, long chapterId, long userId) {
        projects.requireAccessibleProject(projectId, userId);
        var work = workspace.require(chapterId);
        if (work.getProjectId() != projectId) throw conflict("章节不属于当前项目");
        return editions.history(chapterId).stream().map(item -> new ScriptEditionView(item.getId(),
                item.getEditionNumber(), item.getSourceRevision(), item.getEdited(), item.getCreatedAt(),
                item.getModel(), item.getId().equals(work.getEditionId()))).toList();
    }

    public ProductionScript preview(long projectId, long chapterId, long userId, long editionId) {
        projects.requireAccessibleProject(projectId, userId);
        if (workspace.require(chapterId).getProjectId() != projectId) throw conflict("章节不属于当前项目");
        return workspace.script(edition(chapterId, editionId));
    }

    @Transactional
    public ScriptProductionView restore(long projectId, long chapterId, long userId, long editionId, ScreenplayEdit edit) {
        var work = editable(projectId, chapterId, userId, edit);
        var version = edition(chapterId, editionId);
        if (work.getAnalysisStatus() != COMPLETED || !workspace.current(work, version))
            throw conflict("原文已变更，旧稿仅可查看");
        work.setWritingLog(null);
        intake.edited(work, "恢复历史剧本", "已从第 " + version.getEditionNumber() + " 稿恢复为新稿");
        workspace.publish(work, workspace.script(version), version.getRawContent(), null, editionId);
        return read(projectId, chapterId, userId);
    }

    private ScriptEdition edition(long chapterId, long editionId) {
        var version = editions.selectById(editionId);
        if (version == null || version.getChapterId() != chapterId) throw conflict("此版本不属于当前章节");
        return version;
    }

    private StoryChapter editable(long projectId, long chapterId, long userId, ScreenplayEdit edit) {
        projects.requireOwnedProject(projectId, userId);
        var work = workspace.require(chapterId);
        if (work.getProjectId() != projectId || work.getVersion() != edit.expectedVersion())
            throw conflict("剧本已更新，请刷新后重试");
        if (work.getAnalysisStatus() == RUNNING || work.getWritingStatus() == RUNNING)
            throw conflict("请等待当前处理完成");
        return work;
    }

    private boolean blocked(long projectId, long chapterId) {
        return chapters.progress(projectId).stream().takeWhile(row -> row.getChapterId() != chapterId)
                .anyMatch(row -> row.getAnalysisStatus() == STALE || row.getAnalysisStatus() == FAILED);
    }
}
