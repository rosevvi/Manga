package com.manga.agent.generation;
/** 图片供应商路由，不接受模型提供任意服务地址。 */
public enum GenerationProviderKey {
    /** 确定性流程模拟器。 */ FAKE,
    /** OpenAI Images API。 */ OPENAI,
    /** Agnes 图片 API。 */ AGNES,
    /** MiniMax 图片。 */ MINIMAX,
    /** APIMart 异步图片。 */ APIMART
}
