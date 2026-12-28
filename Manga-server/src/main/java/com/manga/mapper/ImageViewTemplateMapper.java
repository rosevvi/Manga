package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.ImageViewTemplate;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface ImageViewTemplateMapper extends BaseMapper<ImageViewTemplate> {
    List<ImageViewTemplate> listOrdered(@Param("enabledOnly") boolean enabledOnly);
}
