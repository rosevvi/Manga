package com.manga.agent.prompt;

/**
 * 提示词设计师任务的执行模式枚举，区分首次起草生成与双语互译。
 */
public enum PromptDraftMode {

    /** 根据项目、画风、章节与资产/镜头素材生成单字段提示词草稿。 */
    GENERATE,

    /** 在英文提示词原稿与中文展示/编辑译文之间进行保真互译。 */
    TRANSLATE;

    /**
     * 将空值回退为 {@link #GENERATE}，兼容历史持久化快照。
     *
     * @param mode 快照中记录的模式，可为 {@code null}
     * @return 非空执行模式
     */
    public static PromptDraftMode resolve(PromptDraftMode mode) {
        return mode == null ? GENERATE : mode;
    }
}
