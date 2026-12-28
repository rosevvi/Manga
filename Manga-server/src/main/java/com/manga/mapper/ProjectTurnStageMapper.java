package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.ProjectModelThought;
import com.manga.entity.ProjectTurnStage;

import java.util.Collection;
import java.util.List;

public interface ProjectTurnStageMapper extends BaseMapper<ProjectTurnStage> {
    List<ProjectTurnStage> forTurns(Collection<Long> ids);
    Long thoughtStage(Long turnId, Long chapterId, String runId, String stageKey);
    void startThought(ProjectModelThought thought);
    void appendThought(ProjectModelThought thought);
    List<ProjectModelThought> thoughts(long turnId);
    void stop(long turnId, long chapterId, String reason);
    void saveStory(ProjectTurnStage stage);
    void updateRunStage(ProjectTurnStage stage);
}
