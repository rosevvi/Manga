package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.StoryChapter;

import java.util.List;

public interface StoryChapterMapper extends BaseMapper<StoryChapter> {
    List<StoryChapter> progress(long projectId);
    List<Long> pendingProjects();
    int advance(StoryChapter work);
    List<StoryChapter> running();
}
