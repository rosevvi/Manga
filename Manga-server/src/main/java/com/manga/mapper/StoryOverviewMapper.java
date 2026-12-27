package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.StoryOverview;

public interface StoryOverviewMapper extends BaseMapper<StoryOverview> {
    void touch(long projectId);
    int edit(StoryOverview overview);
}
