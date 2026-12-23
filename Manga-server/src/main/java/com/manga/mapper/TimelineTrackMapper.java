package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.entity.TimelineTrack;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 多轨时间线轨道表数据访问契约，所有单表 SQL 维护在 XML 中。
 */
public interface TimelineTrackMapper extends BaseMapper<TimelineTrack> {

    /**
     * 按时间线主键顺序查询轨道列表。
     *
     * @param projectId 项目主键
     * @param timelineId 时间线主键
     * @return 按 sort_order 升序排列的轨道列表
     */
    List<TimelineTrack> findByTimelineId(@Param("projectId") long projectId, @Param("timelineId") long timelineId);

    /**
     * 批量按时间线主键集合查询全部轨道，避免 N+1。
     *
     * @param projectId 项目主键
     * @param timelineIds 时间线主键列表
     * @return 轨道列表
     */
    List<TimelineTrack> findByTimelineIds(@Param("projectId") long projectId, @Param("timelineIds") List<Long> timelineIds);

    /**
     * 清空指定时间线的全部轨道（用于重建多轨布局）。
     *
     * @param projectId 项目主键
     * @param timelineId 时间线主键
     * @return 受影响行数
     */
    int deleteByTimelineId(@Param("projectId") long projectId, @Param("timelineId") long timelineId);
}
