package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.ChapterAssetWork;

public interface ChapterAssetWorkMapper extends BaseMapper<ChapterAssetWork> {
    int checkpoint(ChapterAssetWork work);
}
