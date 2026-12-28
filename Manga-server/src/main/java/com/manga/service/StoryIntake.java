package com.manga.service;

import com.manga.agent.application.ChapterImported;
import com.manga.common.enums.ProjectTurnKind;
import com.manga.dto.StoryStage;
import com.manga.entity.ProjectScriptChapter;
import com.manga.entity.StoryChapter;
import com.manga.mapper.StoryChapterMapper;
import com.manga.mapper.StoryboardMapper;
import com.manga.mapper.StoryOverviewMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import static com.manga.agent.profile.AgentProfileKey.SCREENWRITER;
import static com.manga.agent.profile.AgentProfileKey.STORY_ANALYST;
import static com.manga.common.enums.StoryStatus.*;
import static org.springframework.util.StringUtils.hasText;

@Component
@RequiredArgsConstructor
public class StoryIntake {
    private final StoryChapterMapper chapters;
    private final StoryboardMapper boards;
    private final StoryOverviewMapper overviews;
    private final ProjectRevisionService revisions;
    private final StoryWorkspace workspace;
    private final ProjectTimeline timeline;
    private final ApplicationEventPublisher events;

    @EventListener
    public void imported(ChapterImported event) {
        var work = new StoryChapter();
        work.setChapterId(event.chapterId());
        work.setProjectId(event.projectId());
        work.setOwnerId(event.userId());
        var chapter = revisions.chapter(event.projectId(), event.chapterId());
        work.setSourceRevision(chapter.getRevision());
        Long turnId = event.turnId();
        if (turnId == null) {
            turnId = timeline.submit(event.projectId(), event.userId(), ProjectTurnKind.CHAPTER,
                    "新增章节《" + chapter.getTitle() + "》");
        }
        work.setTurnId(turnId);
        work.setVersion(1L);
        work.setAnalysisStatus(PENDING);
        work.setWritingStatus(PENDING);
        chapters.insert(work);
        pending(work, chapter.getTitle());
        invalidateAfter(event.projectId(), event.chapterId(), false, null);
        events.publishEvent(new StoryQueued(event.projectId()));
    }

    /** 同一轮从待处理到完成都写回原有岗位，重试则单独记录本次反馈。 */
    void render(StoryChapter work) {
        String title = revisions.chapter(work.getProjectId(), work.getChapterId()).getTitle();
        String message = "重新优化《" + title + "》";
        if (hasText(work.getFeedback())) message += "\n" + work.getFeedback().strip();
        timeline.stop(work.getTurnId(), work.getChapterId(), "已重新提交剧本优化");
        work.setTurnId(timeline.submit(work.getProjectId(), work.getOwnerId(), ProjectTurnKind.RENDER, message));
        pending(work, title);
    }

    private void pending(StoryChapter work, String title) {
        var queued = new StoryStage(PENDING, null, null, null, null);
        if (work.getAnalysisStatus() == PENDING)
            timeline.stage(work.getTurnId(), work.getChapterId(), title, STORY_ANALYST, queued, null);
        if (work.getWritingStatus() == PENDING)
            timeline.stage(work.getTurnId(), work.getChapterId(), title, SCREENWRITER, queued, null);
    }

    void edited(StoryChapter work, String action, String summary) {
        String title = revisions.chapter(work.getProjectId(), work.getChapterId()).getTitle();
        recordEdit(work, title, null, action, summary);
        if (work.getAnalysisStatus() == PENDING) pending(work, title);
    }

    void deleted(long projectId, ProjectScriptChapter chapter) {
        var board = boards.selectById(chapter.getId());
        if (board != null) timeline.stop(board.getTurnId(), chapter.getId(), "章节已删除");
        recordEdit(workspace.require(chapter.getId()), chapter.getTitle(), null, "删除章节", "章节已删除");
        invalidateAfter(projectId, chapter.getId(), false, null);
    }

    private void recordEdit(StoryChapter work, String title, Long turnId, String action, String summary) {
        timeline.stop(work.getTurnId(), work.getChapterId(), "章节已变更");
        work.setTurnId(turnId != null ? turnId : timeline.submit(work.getProjectId(), work.getOwnerId(),
                ProjectTurnKind.EDIT, action + "《" + title + "》"));
        timeline.note(work.getTurnId(), work.getChapterId(), title, "剧本工作台", summary);
    }

    /** 插入、删除、修改原文只让受影响的上下文过期，保留已发布稿。 */
    void invalidateAfter(long projectId, long chapterId, boolean includeCurrent, Long turnId) {
        overviews.touch(projectId);
        boolean following = false;
        for (var row : chapters.progress(projectId)) {
            boolean current = row.getChapterId() == chapterId;
            if (current) following = true;
            if (!following || (current && !includeCurrent)) continue;
            if (!current && row.getAnalysisStatus() == PENDING) continue;
            var work = workspace.require(row.getChapterId());
            if (current) {
                var chapter = revisions.chapter(projectId, chapterId);
                work.setSourceRevision(chapter.getRevision());
                recordEdit(work, chapter.getTitle(), turnId, "修改章节原文", "已保存原文，剧本待更新");
            } else {
                timeline.stop(work.getTurnId(), work.getChapterId(), "前文已变更，剧本待更新");
            }
            work.setFeedback(null);
            work.setAnalysisStatus(STALE);
            work.setAnalysisLog(null);
            work.setWritingLog(null);
            work.setWritingStatus(STALE);
            work.setProductionMode(null);
            workspace.advance(work);
        }
    }
}
