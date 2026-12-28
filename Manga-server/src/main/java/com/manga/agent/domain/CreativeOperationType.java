package com.manga.agent.domain;

/**
 * 定义创作运行承载的稳定业务操作类型。
 */
public enum CreativeOperationType {

    /** 与创作助手进行一次对话推理。 */
    ASSISTANT_CHAT,

    /** 使用选定的制作稿识别章节资产并补充形态设定。 */
    EXTRACT_CHAPTER_ASSETS,

    /** 为项目资产图片项发起生成提案。 */
    GENERATE_ASSET_IMAGE;

    /** 属于资产图生成类的媒体作业操作。 */
    public boolean isMediaGeneration() {
        return this == GENERATE_ASSET_IMAGE;
    }
}
