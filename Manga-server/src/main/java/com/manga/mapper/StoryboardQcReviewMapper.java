package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.common.enums.QcReviewerType;
import com.manga.common.enums.QcTargetType;
import com.manga.entity.StoryboardQcReview;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 分镜关键帧与候选视频质量控制审核数据访问契约，所有 SQL 统一维护在 XML 中并走单表索引。
 */
public interface StoryboardQcReviewMapper extends BaseMapper<StoryboardQcReview> {

    /**
     * 查询单个镜头下（可选按对象类型与对象主键过滤）的全部审核记录，按时间倒序排列。
     *
     * @param projectId 项目主键
     * @param shotId 镜头主键
     * @param targetType 可选审核对象类型（FRAME / TAKE）
     * @param targetId 可选审核对象主键
     * @return 审核记录列表
     */
    List<StoryboardQcReview> findByShot(
            @Param("projectId") long projectId,
            @Param("shotId") long shotId,
            @Param("targetType") QcTargetType targetType,
            @Param("targetId") Long targetId);

    /**
     * 查询单个镜头下最近若干条针对候选视频的审核记录（按时间倒序），用于连续同类缺陷熔断判定。
     *
     * @param projectId 项目主键
     * @param shotId 镜头主键
     * @param limit 最大返回条数
     * @return 最近审核记录列表
     */
    List<StoryboardQcReview> findRecentTakeReviewsByShot(
            @Param("projectId") long projectId,
            @Param("shotId") long shotId,
            @Param("limit") int limit);

    /**
     * 按项目（及可选场次）查询全部审核记录，用于统计 VLM 与人工真值配对混淆矩阵。
     *
     * @param projectId 项目主键
     * @param sceneId 可选导演场次主键，为空时聚合项目全局标注集
     * @param reviewerType 可选审核者类型过滤
     * @return 审核记录列表
     */
    List<StoryboardQcReview> findByProjectAndScene(
            @Param("projectId") long projectId,
            @Param("sceneId") Long sceneId,
            @Param("reviewerType") QcReviewerType reviewerType);
}
