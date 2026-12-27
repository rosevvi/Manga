package com.manga.service;

import com.manga.agent.application.ChapterImported;
import com.manga.entity.StoryChapter;
import com.manga.mapper.StoryChapterMapper;
import com.manga.mapper.StoryOverviewMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import static com.manga.common.enums.StoryStatus.*;

@Component
@RequiredArgsConstructor
public class StoryIntake {
    private final StoryChapterMapper chapters;
    private final StoryOverviewMapper overviews;
    private final ProjectRevisionService revisions;
    private final StoryWorkspace workspace;
    private final ApplicationEventPublisher events;

    @EventListener
    public void imported(ChapterImported event) {
        var work = new StoryChapter();
        work.setChapterId(event.chapterId());
        work.setProjectId(event.projectId());
        work.setOwnerId(event.userId());
        work.setSourceRevision(revisions.chapter(event.projectId(), event.chapterId()).getRevision());
        work.setVersion(1L);
        work.setAnalysisStatus(PENDING);
        work.setWritingStatus(PENDING);
        chapters.insert(work);
        invalidateAfter(event.projectId(), event.chapterId(), false);
        events.publishEvent(new StoryQueued(event.projectId()));
    }

    /** 插入、删除、修改原文只让受影响的上下文过期，保留已发布稿。 */
    void invalidateAfter(long projectId, long chapterId, boolean includeCurrent) {
        overviews.touch(projectId);
        boolean following = false;
        for (var row : chapters.progress(projectId)) {
            boolean current = row.getChapterId() == chapterId;
            if (current) following = true;
            if (!following || (current && !includeCurrent)) continue;
            if (!current && row.getAnalysisStatus() == PENDING) continue;
            var work = workspace.require(row.getChapterId());
            if (current) work.setSourceRevision(revisions.chapter(projectId, chapterId).getRevision());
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
