package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.CreativeRun;
import com.manga.entity.MangaTask;
import com.manga.entity.ProjectTurn;

import java.util.Collection;
import java.util.List;

public interface ProjectTurnMapper extends BaseMapper<ProjectTurn> {
    Long importTurnId(long taskId);
    Long chatTurnId(String runId);
    List<ProjectTurn> page(long projectId, long userId, Long beforeId, int limit);
    List<MangaTask> imports(long projectId, long userId, List<Long> ids);
    List<String> unconfirmedImageRuns(long projectId, long userId, Collection<String> ids);
    List<CreativeRun> runs(long projectId, long userId, Collection<String> ids);
}
