package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.AssetVariant;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface AssetVariantMapper extends BaseMapper<AssetVariant> {
    List<AssetVariant> findByAssets(@Param("assetIds") List<Long> assetIds);
    void updateClues(AssetVariant variant);
    int saveDesign(AssetVariant variant);
}
