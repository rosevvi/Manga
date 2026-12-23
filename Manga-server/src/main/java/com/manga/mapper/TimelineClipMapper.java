package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.TimelineClip;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 多轨时间线素材片段表数据访问契约，所有单表 SQL 维护在 XML 中。
 */
public interface TimelineClipMapper extends BaseMapper<TimelineClip> {

    /**
     * 按时间线主键查询全部素材片段（按轨道与入点升序）。
     *
     * @param projectId 项目主键
     * @param timelineId 时间线主键
     * @return 素材片段列表
     */
    List<TimelineClip> findByTimelineId(@Param("projectId") long projectId, @Param("timelineId") long timelineId);

    /**
     * 批量按时间线主键集合查询全部片段，避免多表联查。
     *
     * @param projectId 项目主键
     * @param timelineIds 时间线主键列表
     * @return 素材片段列表
     */
    List<TimelineClip> findByTimelineIds(@Param("projectId") long projectId, @Param("timelineIds") List<Long> timelineIds);

    /**
     * 清空指定时间线的全部素材片段。
     *
     * @param projectId 项目主键
     * @param timelineId 时间线主键
     * @return 受影响行数
     */
    int deleteByTimelineId(@Param("projectId") long projectId, @Param("timelineId") long timelineId);
}
