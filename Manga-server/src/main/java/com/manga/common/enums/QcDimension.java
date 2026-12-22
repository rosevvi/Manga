package com.manga.common.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * Manga 2.0 质量门禁五大核心检查维度，并与默认回退返工阶段绑定。
 */
@Getter
@RequiredArgsConstructor
public enum QcDimension {
    /** 叙事意图：静音下能否看懂冲突、施压与人物回应。 */
    NARRATIVE_INTENT("叙事意图", QcRollbackStage.S1_SCENE_DIRECTING),
    /** 首帧与构图：站位、朝向、间距、蒙面与持剑等 mustShow 是否成立。 */
    KEYFRAME_COMPOSITION("首帧与构图", QcRollbackStage.S3_KEYFRAME),
    /** 动作过程：触发时机、动作完成度、无穿模换手与无异常乱切。 */
    MOTION_PROCESS("动作过程", QcRollbackStage.S4_ACTION_OR_MODEL),
    /** 身份与连续性：换镜后无换脸、不丢道具、服装不突变、不重复已完成动作。 */
    IDENTITY_CONTINUITY("身份与连续性", QcRollbackStage.S3_KEYFRAME),
    /** 声画关系：跨镜对白时听者不误开口、音画落点自然。 */
    AUDIO_VISUAL("声画关系", QcRollbackStage.S2_SHOT_SPEC);

    /** 中文维度名称。 */
    private final String label;
    /** 该维度失败时优先建议回退的阶段。 */
    private final QcRollbackStage defaultRollbackStage;
}
