package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.dto.BoardProgress;
import com.manga.entity.StoryboardWork;

import java.util.List;

public interface StoryboardMapper extends BaseMapper<StoryboardWork> {
    BoardProgress progress(long projectId);
    int advance(StoryboardWork work);
    List<StoryboardWork> active();
}
