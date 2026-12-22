package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.common.enums.ShotFrameRole;
import com.manga.common.enums.ShotMediaReviewStatus;
import com.manga.entity.StoryboardShotFrame;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 分镜首尾关键帧多版本数据访问契约，所有 SQL 均定义在 XML 中并走单表索引。
 */
public interface StoryboardShotFrameMapper extends BaseMapper<StoryboardShotFrame> {

    /**
     * 批量按镜头主键列表查询所有关键帧版本，供单场视图无 JOIN 装配。
     *
     * @param projectId 项目主键
     * @param shotIds 镜头主键集合
     * @return 按 shot_id、frame_role、version_no 倒序排列的关键帧列表
     */
    List<StoryboardShotFrame> findByShotIds(@Param("projectId") long projectId, @Param("shotIds") List<Long> shotIds);

    /**
     * 查询项目内所有带依赖引用的非过期关键帧（仅取轻量列），用于上游变更精准标脏。
     *
     * @param projectId 项目主键
     * @param shotIds 可选限定镜头主键集合，为空时扫描项目内全部未过期关键帧
     * @return 轻量关键帧列表
     */
    List<StoryboardShotFrame> findActiveDependencies(
            @Param("projectId") long projectId,
            @Param("shotIds") List<Long> shotIds);

    /**
     * 按项目与主键查询单个关键帧。
     *
     * @param projectId 项目主键
     * @param frameId 关键帧主键
     * @return 关键帧实体，不存在返回 null
     */
    StoryboardShotFrame findByProjectAndId(@Param("projectId") long projectId, @Param("frameId") long frameId);

    /**
     * 查询同镜头同帧用途的下一个递增版本号。
     *
     * @param shotId 镜头主键
     * @param frameRole 帧用途（FIRST / LAST）
     * @return 下一个正整数版本号
     */
    int findNextVersionNo(@Param("shotId") long shotId, @Param("frameRole") ShotFrameRole frameRole);

    /**
     * 更新关键帧人工审核结果（不影响生成状态与过期标志）。
     *
     * @param projectId 项目主键
     * @param frameId 关键帧主键
     * @param reviewStatus 审核结论
     * @param reviewNote 审核备注
     * @param clearStale 是否同时人工确认清除待复核标志
     * @param actor 操作者标识
     * @return 受影响行数
     */
    int updateReview(
            @Param("projectId") long projectId,
            @Param("frameId") long frameId,
            @Param("reviewStatus") ShotMediaReviewStatus reviewStatus,
            @Param("reviewNote") String reviewNote,
            @Param("clearStale") boolean clearStale,
            @Param("actor") String actor);

    /**
     * 在生成作业完成转存时按 BIGINT 主键回填产物引用与媒体地址。
     *
     * @param generationJobId 关联的 manga_generation_job.id 主键
     * @param artifactId 已发布产物主键
     * @param mediaUrl 平台转存地址
     * @param actor 操作者标识
     * @return 受影响行数
     */
    int bindArtifactByJobId(
            @Param("generationJobId") long generationJobId,
            @Param("artifactId") long artifactId,
            @Param("mediaUrl") String mediaUrl,
            @Param("actor") String actor);

    /**
     * 批量将受上游变更影响的关键帧标记为待复核（保留已有图片与采用状态）。
     *
     * @param projectId 项目主键
     * @param frameIds 受影响关键帧主键列表
     * @param staleReason 待复核原因说明
     * @param actor 操作者标识
     * @return 受影响行数
     */
    int markStaleByIds(
            @Param("projectId") long projectId,
            @Param("frameIds") List<Long> frameIds,
            @Param("staleReason") String staleReason,
            @Param("actor") String actor);

    /**
     * 批量清除经人工确认保留旧版的关键帧待复核标记。
     *
     * @param projectId 项目主键
     * @param frameIds 关键帧主键列表
     * @param actor 操作者标识
     * @return 受影响行数
     */
    int clearStaleByIds(
            @Param("projectId") long projectId,
            @Param("frameIds") List<Long> frameIds,
            @Param("actor") String actor);
}
