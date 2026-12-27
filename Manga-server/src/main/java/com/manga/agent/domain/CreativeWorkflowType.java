package com.manga.agent.domain;

/**
 * 定义可独立版本化的创作工作流类型。
 */
public enum CreativeWorkflowType {

    /** 单 Director 助手对话工作流。 */
    ASSISTANT_CHAT,

    /** 识别章节资产并加入项目目录。 */
    CHAPTER_ASSETS,

    /** 项目资产图的审批、生成和原位替换。 */
    ASSET_IMAGE,
    /** 读取冻结的创作素材并返回一个字段草稿。 */
    PROMPT_DRAFT,
    /** 由美术概念设计师读取资产与项目风格素材并产出深化视觉设定。 */
    ASSET_CONCEPT,
    /** 由美术概念设计师通读项目剧本与资产清单并产出/增量更新世界美术圣经与场景拓扑。 */
    WORLD_BIBLE;

    /** 根据稳定业务操作选择对应的工作流类型。 */
    public static CreativeWorkflowType fromOperation(CreativeOperationType operationType) {
        return switch (operationType) {
            case ASSISTANT_CHAT -> ASSISTANT_CHAT;
            case EXTRACT_CHAPTER_ASSETS -> CHAPTER_ASSETS;
            case GENERATE_ASSET_IMAGE -> ASSET_IMAGE;
            case GENERATE_PROMPT_DRAFT -> PROMPT_DRAFT;
            case ENHANCE_ASSET_CONCEPT -> ASSET_CONCEPT;
            case GENERATE_WORLD_BIBLE -> WORLD_BIBLE;
        };
    }
}
