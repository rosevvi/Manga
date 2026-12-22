package com.manga.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.manga.common.enums.QcReviewerType;
import com.manga.common.enums.QcRollbackStage;
import com.manga.common.enums.QcTargetType;
import com.manga.common.enums.QcVerdict;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 分镜关键帧与候选视频的质量控制审核记录实体（对应 {@code manga_storyboard_qc_review}），
 * 统一承接人工盲审门禁与 VLM 辅助初筛，便于按目标产物配对统计误判率与漏判率。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@TableName("manga_storyboard_qc_review")
public class StoryboardQcReview {

    /** 自增主键。 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 所属项目主键。 */
    private Long projectId;

    /** 所属导演场次主键（可为空）。 */
    private Long sceneId;

    /** 所属分镜主键。 */
    private Long shotId;

    /** 审核对象类型（FRAME / TAKE）。 */
    private QcTargetType targetType;

    /** 审核对象主键（shot_frame.id 或 shot_take.id）。 */
    private Long targetId;

    /** 审核来源（HUMAN / VLM）。 */
    private QcReviewerType reviewerType;

    /** 审核结论（PASS / REJECT / NEEDS_HUMAN_REVIEW）。 */
    private QcVerdict verdict;

    /** 关键事件一票否决硬门禁是否触发失败。 */
    private Boolean hardGateFailed;

    /** 首个明显缺陷发生的时间点（毫秒）。 */
    private Integer firstFailureMs;

    /** 推荐回退返工阶段。 */
    private QcRollbackStage recommendedRollbackStage;

    /** VLM 辅助质检所用模型名称（人工审核为空）。 */
    private String vlmModelName;

    /** VLM 判定置信度（0.000–1.000）。 */
    private BigDecimal confidence;

    /** 逐条 requiredEvents 核查明细 JSON。 */
    private String eventChecksJson;

    /** 结构化缺陷清单 JSON。 */
    private String issuesJson;

    /** 稀疏+触发区间加密抽帧时间点与证据 JSON。 */
    private String sampledFramesJson;

    /** 总结说明或静音复述记录。 */
    private String summary;

    /** 创建时间。 */
    private LocalDateTime createdAt;

    /** 更新时间。 */
    private LocalDateTime updatedAt;

    /** 创建操作者。 */
    private String createdBy;

    /** 更新操作者。 */
    private String updatedBy;
}
