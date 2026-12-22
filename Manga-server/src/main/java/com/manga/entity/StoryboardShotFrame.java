package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.manga.common.enums.ShotFrameRole;
import com.manga.common.enums.ShotMediaReviewStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 分镜首尾关键帧多版本实体：通过 {@code artifactId} 复用平台产物，通过 {@code generationJobId}
 * 明确关联 {@code manga_generation_job.id}，并将生成状态、审核结论与依赖过期三者独立记录。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("manga_storyboard_shot_frame")
public class StoryboardShotFrame {

    /** 关键帧版本主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属项目主键。 */
    private Long projectId;
    /** 所属分镜镜头主键。 */
    private Long shotId;
    /** 帧用途：FIRST / LAST。 */
    private ShotFrameRole frameRole;
    /** 同镜头同用途递增版本号。 */
    private Integer versionNo;
    /** 关联生成作业主键 manga_generation_job.id（BIGINT 主键，非业务字符串 job_id）。 */
    private Long generationJobId;
    /** 复用的平台产物主键 manga_creative_artifact.id。 */
    private Long artifactId;
    /** 图片地址（优先跟随 artifactId，兼容手动上传）。 */
    private String mediaUrl;
    /** 页面提示词草稿。 */
    private String promptDraft;
    /** 实际编译提交给供应商的提示词。 */
    private String submittedPrompt;
    /** 不可变输入快照 JSON（场次、分镜、资产、对白与模型配置版本）。 */
    private String inputSnapshotJson;
    /** 精确上游依赖引用 JSON，用于不误伤的局部标脏判定。 */
    private String dependencyRefsJson;
    /** 人工或辅助审核结论（独立于生成状态与过期标志）。 */
    private ShotMediaReviewStatus reviewStatus;
    /** 审核说明或返工原因。 */
    private String reviewNote;
    /** 上游依赖是否过期（true 表示待复核，仍可继续查看或播放）。 */
    private Boolean stale;
    /** 依赖过期说明。 */
    private String staleReason;
    /** 创建时间。 */
    private LocalDateTime createdAt;
    /** 更新时间。 */
    private LocalDateTime updatedAt;
    /** 创建操作者。 */
    private String createdBy;
    /** 最后更新操作者。 */
    private String updatedBy;
}
