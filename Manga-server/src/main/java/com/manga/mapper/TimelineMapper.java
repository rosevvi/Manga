package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.common.enums.TimelineExportStatus;
import com.manga.entity.Timeline;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 多轨精剪时间线主表数据访问契约，所有 SQL 统一维护在 XML 中。
 */
public interface TimelineMapper extends BaseMapper<Timeline> {

    /**
     * 按项目及可选导演场次查询时间线列表。
     *
     * @param projectId 项目主键
     * @param sceneId 可选导演场次主键
     * @return 按更新时间倒序排列的时间线列表
     */
    List<Timeline> findByProject(@Param("projectId") long projectId, @Param("sceneId") Long sceneId);

    /**
     * 按项目与主键查询单条时间线。
     *
     * @param projectId 项目主键
     * @param timelineId 时间线主键
     * @return 时间线实体，不存在返回 null
     */
    Timeline findByProjectAndId(@Param("projectId") long projectId, @Param("timelineId") long timelineId);

    /**
     * 更新时间线标题、画面规格、总时长与混音配置。
     *
     * @param timeline 时间线实体
     * @param projectId 项目主键
     * @return 受影响行数
     */
    int updateMetaInProject(@Param("timeline") Timeline timeline, @Param("projectId") long projectId);

    /**
     * 回写时间线 FFmpeg 导出状态、成片产物、导出脚本及诊断说明。
     *
     * @param projectId 项目主键
     * @param timelineId 时间线主键
     * @param exportStatus 导出状态
     * @param exportedArtifactId 成片产物主键（可为空）
     * @param exportedMediaUrl 成片地址（可为空）
     * @param exportScript FFmpeg 完整导出脚本与 SRT
     * @param exportError 错误或环境诊断说明
     * @param actor 操作者标识
     * @return 受影响行数
     */
    int updateExportResult(
            @Param("projectId") long projectId,
            @Param("timelineId") long timelineId,
            @Param("exportStatus") TimelineExportStatus exportStatus,
            @Param("exportedArtifactId") Long exportedArtifactId,
            @Param("exportedMediaUrl") String exportedMediaUrl,
            @Param("exportScript") String exportScript,
            @Param("exportError") String exportError,
            @Param("actor") String actor);

    /**
     * 删除项目下指定时间线（级联删除轨道与片段）。
     *
     * @param projectId 项目主键
     * @param timelineId 时间线主键
     * @return 受影响行数
     */
    int deleteInProject(@Param("projectId") long projectId, @Param("timelineId") long timelineId);
}
