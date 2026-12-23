package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.manga.common.enums.LipSyncStatus;
import com.manga.common.enums.ShotDriveMode;
import com.manga.common.enums.ShotMediaReviewStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 分镜候选视频多版本实体：保留多轮候选样本、独立剪辑裁切点（{@code trimStartMs}/{@code trimEndMs}）、
 * 不可变输入快照、P0 对照实验组与复盘评估数据，并将生成状态、审核结论与依赖过期分开记录。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("manga_storyboard_shot_take")
public class StoryboardShotTake {

    /** 候选视频主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属项目主键。 */
    private Long projectId;
    /** 所属分镜镜头主键。 */
    private Long shotId;
    /** 同镜头递增候选序号。 */
    private Integer takeNo;
    /** P0 对照实验组标记（如 A/B/C/D/E/PROD）。 */
    private String experimentGroup;
    /** 本次生成实际驱动模式。 */
    private ShotDriveMode driveMode;
    /** 关联生成作业主键 manga_generation_job.id（BIGINT 主键，非业务字符串 job_id）。 */
    private Long generationJobId;
    /** 复用的平台产物主键 manga_creative_artifact.id。 */
    private Long artifactId;
    /** 视频地址（优先跟随 artifactId）。 */
    private String mediaUrl;
    /** 供应商路由键。 */
    private String providerKey;
    /** 实际调用模型编码。 */
    private String modelName;
    /** 供应商实际生成秒数。 */
    private Integer generationSeconds;
    /** 当前候选独立剪辑入点（毫秒），切换候选保留各自剪辑点。 */
    private Integer trimStartMs;
    /** 当前候选独立剪辑出点（毫秒），为空表示播放至片尾。 */
    private Integer trimEndMs;
    /** 页面原始动作稿。 */
    private String promptDraft;
    /** 最终编译提交给供应商的脱敏提示词。 */
    private String submittedPrompt;
    /** 不可变脱敏入参快照 JSON（首尾帧、参考图顺序、分辨率、种子、配置版本）。 */
    private String inputSnapshotJson;
    /** 精确上游依赖引用 JSON，用于精准判断是否过期。 */
    private String dependencyRefsJson;
    /** 人工或辅助审核结论（独立于生成状态与过期标志）。 */
    private ShotMediaReviewStatus reviewStatus;
    /** 对照实验与复盘评估 JSON。 */
    private String evaluationJson;
    /** 上游依赖是否过期（上游修改后已采用视频仍可播放，仅提示待复核）。 */
    private Boolean stale;
    /** 依赖过期说明。 */
    private String staleReason;
    /** 按需口型同步后的视频产物主键。 */
    private Long lipsyncArtifactId;
    /** 按需口型同步后的视频播放地址。 */
    private String lipsyncMediaUrl;
    /** 按需口型同步状态与自动跳过原因。 */
    private LipSyncStatus lipsyncStatus;
    /** P5 动作/运镜参考视频或 3D 白模导出的参考地址。 */
    private String motionRefUrl;
    /** P5 动作参考、姿态关键帧与 3D 白模预演元数据 JSON。 */
    private String motionRefMetaJson;
    /** 创建时间。 */
    private LocalDateTime createdAt;
    /** 更新时间。 */
    private LocalDateTime updatedAt;
    /** 创建操作者。 */
    private String createdBy;
    /** 最后更新操作者。 */
    private String updatedBy;
}
