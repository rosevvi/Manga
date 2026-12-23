package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.common.enums.LipSyncStatus;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.enums.ShotMediaReviewStatus;
import com.manga.entity.StoryboardShotTake;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 分镜候选视频多版本数据访问契约，所有 SQL 统一维护在 XML 中并走单表索引。
 */
public interface StoryboardShotTakeMapper extends BaseMapper<StoryboardShotTake> {

    /**
     * 批量按镜头主键列表查询全部候选视频版本。
     *
     * @param projectId 项目主键
     * @param shotIds 镜头主键集合
     * @return 按 shot_id、take_no 倒序排列的候选视频列表
     */
    List<StoryboardShotTake> findByShotIds(@Param("projectId") long projectId, @Param("shotIds") List<Long> shotIds);

    /**
     * 查询项目内未过期且带依赖引用的候选视频轻量记录，用于精准标脏。
     *
     * @param projectId 项目主键
     * @param shotIds 可选限定镜头主键集合
     * @return 轻量候选视频列表
     */
    List<StoryboardShotTake> findActiveDependencies(
            @Param("projectId") long projectId,
            @Param("shotIds") List<Long> shotIds);

    /**
     * 按项目与主键查询单个候选视频。
     *
     * @param projectId 项目主键
     * @param takeId 候选视频主键
     * @return 候选视频实体，不存在返回 null
     */
    StoryboardShotTake findByProjectAndId(@Param("projectId") long projectId, @Param("takeId") long takeId);

    /**
     * 查询同镜头的下一个候选序号。
     *
     * @param shotId 镜头主键
     * @return 下一个正整数候选号
     */
    int findNextTakeNo(@Param("shotId") long shotId);

    /**
     * 更新单个候选视频的裁切区间、审核结论、实验复盘数据及可选过期重置。
     *
     * @param projectId 项目主键
     * @param takeId 候选视频主键
     * @param trimStartMs 剪辑入点（毫秒）
     * @param trimEndMs 剪辑出点（毫秒，可为空）
     * @param experimentGroup 实验组标识
     * @param reviewStatus 审核结论
     * @param evaluationJson 复盘评估 JSON
     * @param clearStale 是否同时确认清除待复核标志
     * @param actor 操作者标识
     * @return 受影响行数
     */
    int updateTakeReviewAndTrim(
            @Param("projectId") long projectId,
            @Param("takeId") long takeId,
            @Param("trimStartMs") int trimStartMs,
            @Param("trimEndMs") Integer trimEndMs,
            @Param("experimentGroup") String experimentGroup,
            @Param("reviewStatus") ShotMediaReviewStatus reviewStatus,
            @Param("evaluationJson") String evaluationJson,
            @Param("clearStale") boolean clearStale,
            @Param("actor") String actor);

    /**
     * 在视频作业完成转存时按 BIGINT 主键回填产物引用与播放地址。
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
     * 批量将受上游变更影响的候选视频标记为待复核（保留可播放与采用指针）。
     *
     * @param projectId 项目主键
     * @param takeIds 受影响候选视频主键列表
     * @param staleReason 待复核原因说明
     * @param actor 操作者标识
     * @return 受影响行数
     */
    int markStaleByIds(
            @Param("projectId") long projectId,
            @Param("takeIds") List<Long> takeIds,
            @Param("staleReason") String staleReason,
            @Param("actor") String actor);

    /**
     * 批量清除经人工确认保留旧版的候选视频待复核标记。
     *
     * @param projectId 项目主键
     * @param takeIds 候选视频主键列表
     * @param actor 操作者标识
     * @return 受影响行数
     */
    int clearStaleByIds(
            @Param("projectId") long projectId,
            @Param("takeIds") List<Long> takeIds,
            @Param("actor") String actor);

    /**
     * 更新候选视频按需口型同步结果（含自动跳过原因或新生成的口型视频产物）。
     *
     * @param projectId 项目主键
     * @param takeId 候选视频主键
     * @param lipsyncArtifactId 口型同步产物主键（可为空）
     * @param lipsyncMediaUrl 口型同步视频地址（可为空）
     * @param lipsyncStatus 口型状态
     * @param actor 操作者标识
     * @return 受影响行数
     */
    int updateLipSync(
            @Param("projectId") long projectId,
            @Param("takeId") long takeId,
            @Param("lipsyncArtifactId") Long lipsyncArtifactId,
            @Param("lipsyncMediaUrl") String lipsyncMediaUrl,
            @Param("lipsyncStatus") LipSyncStatus lipsyncStatus,
            @Param("actor") String actor);

    /**
     * 挂载 P5 动作/运镜参考视频、姿态关键帧或 3D 白模预演元数据，并可选更新驱动模式。
     *
     * @param projectId 项目主键
     * @param takeId 候选视频主键
     * @param driveMode 可选更新的驱动模式（为空保持原值）
     * @param motionRefUrl 动作参考视频或白模导出地址
     * @param motionRefMetaJson 结构化动作/白模元数据 JSON
     * @param actor 操作者标识
     * @return 受影响行数
     */
    int updateMotionRef(
            @Param("projectId") long projectId,
            @Param("takeId") long takeId,
            @Param("driveMode") ShotDriveMode driveMode,
            @Param("motionRefUrl") String motionRefUrl,
            @Param("motionRefMetaJson") String motionRefMetaJson,
            @Param("actor") String actor);
}
