package com.manga.agent.domain;

/**
 * 定义创作运行承载的稳定业务操作类型。
 */
public enum CreativeOperationType {

    /** 与创作助手进行一次对话推理。 */
    ASSISTANT_CHAT,

    /** 导入后识别并登记本章资产。 */
    EXTRACT_CHAPTER_ASSETS,

    /** 为项目资产图片项发起生成提案。 */
    GENERATE_ASSET_IMAGE,
    /** 为创作表单生成单个文本字段的候选内容。 */
    GENERATE_PROMPT_DRAFT,
    /** 为角色、场景或道具资产生成美术概念视觉深化设定（由美术概念设计师执行）。 */
    ENHANCE_ASSET_CONCEPT,
    /** 为项目生成或增量更新《世界美术圣经》及场景空间拓扑（由美术概念设计师执行）。 */
    GENERATE_WORLD_BIBLE;

    /** 属于资产图生成类的媒体作业操作。 */
    public boolean isMediaGeneration() {
        return this == GENERATE_ASSET_IMAGE;
    }

    /** 属于基于冻结表单上下文的单轮文本起草操作（提示词设计、资产美术深化或世界美术圣经生成）。 */
    public boolean isFieldDraft() {
        return this == GENERATE_PROMPT_DRAFT
                || this == ENHANCE_ASSET_CONCEPT
                || this == GENERATE_WORLD_BIBLE;
    }
}
