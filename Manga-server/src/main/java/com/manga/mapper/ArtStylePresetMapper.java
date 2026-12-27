package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.ArtStylePreset;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ArtStylePresetMapper extends BaseMapper<ArtStylePreset> {
    List<ArtStylePreset> listOrdered();

    List<ArtStylePreset> listNames();

    boolean usedByProject(@Param("key") String key);
}
