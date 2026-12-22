package com.manga.common.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 失败归因推荐回退返工的确定性生产阶段（对齐 Manga 2.0 七阶段管线 S0–S5）。
 */
@Getter
@RequiredArgsConstructor
public enum QcRollbackStage {
    /** 回退至 S0 资产设定或造型状态变体。 */
    S0_ASSET("S0 资产与造型变体"),
    /** 回退至 S1 场次导演卡与连续性圣经（冲突、动机、轴线）。 */
    S1_SCENE_DIRECTING("S1 场次导演卡与轴线"),
    /** 回退至 S2 单镜规格、景别构图或说话人标注。 */
    S2_SHOT_SPEC("S2 单镜规格与说话标注"),
    /** 回退至 S3 关键帧首帧/尾帧重绘或参考素材修正。 */
    S3_KEYFRAME("S3 关键帧重绘与参考图"),
    /** 回退至 S4 动作提示词瘦身、升档驱动模式（L1–L5）或切换模型。 */
    S4_ACTION_OR_MODEL("S4 动作稿/驱动升档/切模型"),
    /** 回退至 S5 独立音轨、台词落点与剪辑裁切点。 */
    S5_AUDIO_TIMING("S5 独立音轨与剪辑点");

    /** 中文展示名称。 */
    private final String label;
}
