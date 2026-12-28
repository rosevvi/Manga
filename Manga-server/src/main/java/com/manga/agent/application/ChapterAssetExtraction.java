package com.manga.agent.application;

import com.manga.dto.ChapterAssetAttempt;
import com.manga.entity.ChapterAssetWork;
import com.manga.entity.CreativeRun;
import com.manga.mapper.ChapterAssetWorkMapper;
import com.manga.mapper.StoryChapterMapper;
import com.manga.repository.CreativeRunRepository;
import com.manga.service.ProjectService;
import com.manga.service.ProjectTimeline;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Objects;

@Service
@RequiredArgsConstructor
public class ChapterAssetExtraction {
    private final CreativeRunRepository runs;
    private final ProjectService projects;
    private final ProjectTimeline timeline;
    private final ChapterAssetWorkMapper progress;
    private final StoryChapterMapper chapters;

    /** 与任务一同入队。同版本识别已完成时，继续补齐未完成的形态。 */
    public void queue(CreativeRun run) {
        long chapterId = run.getTargetId();
        long version = chapters.selectById(chapterId).getVersion();
        var previous = progress.selectById(chapterId);
        var next = new ChapterAssetWork();
        next.setChapterId(chapterId);
        next.setStoryVersion(version);
        next.setRunId(run.getRunId());
        if (previous != null) {
            if (previous.getStoryVersion() == version && previous.getIdentifiedAt() != null && previous.getFinishedAt() == null) {
                next.setRecognitionModel(previous.getRecognitionModel());
                next.setStartedAt(previous.getStartedAt());
                next.setIdentifiedAt(previous.getIdentifiedAt());
                next.setAssetCount(previous.getAssetCount());
                next.setDesignDone(previous.getDesignDone());
                next.setDesignTotal(previous.getDesignTotal());
            }
            progress.deleteById(chapterId);
        }
        progress.insert(next);
        if (next.getIdentifiedAt() != null) timeline.resumeDesign(next);
    }

    @Transactional(readOnly = true)
    public ChapterAssetAttempt latest(long projectId, long chapterId, long userId) {
        projects.requireAccessibleProject(projectId, userId);
        var work = progress.selectById(chapterId);
        if (work == null) return null;
        return runs.findByRunId(work.getRunId())
                .filter(run -> Objects.equals(run.getProjectId(), projectId) && run.getUserId() == userId)
                .map(run -> new ChapterAssetAttempt(run.getRunId(), run.getStatus(),
                        run.getErrorMessage(), work))
                .orElse(null);
    }
}
