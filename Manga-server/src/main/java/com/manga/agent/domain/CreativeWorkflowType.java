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
    ASSET_IMAGE;

    /** 根据稳定业务操作选择对应的工作流类型。 */
    public static CreativeWorkflowType fromOperation(CreativeOperationType operationType) {
        return switch (operationType) {
            case ASSISTANT_CHAT -> ASSISTANT_CHAT;
            case EXTRACT_CHAPTER_ASSETS -> CHAPTER_ASSETS;
            case GENERATE_ASSET_IMAGE -> ASSET_IMAGE;
        };
    }
}
