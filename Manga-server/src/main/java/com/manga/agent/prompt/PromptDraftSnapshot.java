package com.manga.agent.prompt;

/**
 * 持久化进 CreativeStep 的提示词任务快照，不含任何图片链接、账号或模型密钥。
 */
public record PromptDraftSnapshot(
        /** 请求规范化指纹，用于幂等重放校验。 */
        String requestFingerprint,
        /** 执行模式：起草生成或双语互译；历史快照为空时默认按起草模式处理。 */
        PromptDraftMode mode,
        /** 起草模式下的创作上下文。 */
        PromptDraftContext context,
        /** 互译模式下的翻译上下文。 */
        PromptTranslationContext translation
) {

    /**
     * 构造起草模式快照。
     *
     * @param requestFingerprint 请求指纹
     * @param context 创作上下文
     * @return 起草模式快照
     */
    public static PromptDraftSnapshot generate(String requestFingerprint, PromptDraftContext context) {
        return new PromptDraftSnapshot(requestFingerprint, PromptDraftMode.GENERATE, context, null);
    }

    /**
     * 构造双语互译模式快照。
     *
     * @param requestFingerprint 请求指纹
     * @param translation 翻译上下文
     * @return 互译模式快照
     */
    public static PromptDraftSnapshot translate(String requestFingerprint, PromptTranslationContext translation) {
        return new PromptDraftSnapshot(requestFingerprint, PromptDraftMode.TRANSLATE, null, translation);
    }
}
