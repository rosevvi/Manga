package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.ScriptEdition;

import java.util.List;

public interface ScriptEditionMapper extends BaseMapper<ScriptEdition> {
    List<ScriptEdition> history(long chapterId);
}
