package com.manga.agent.generation;
/** 图片和视频供应商路由，不接受模型提供任意服务地址。 */
public enum GenerationProviderKey {
    /** 确定性流程模拟器。 */ FAKE,
    /** OpenAI Images API。 */ OPENAI,
    /** Agnes 图片及视频 API。 */ AGNES,
    /** MiniMax H3 图片及视频。 */ MINIMAX,
    /** Vectron H3 视频。 */ VECTRON_MINIMAX,
    /** APIMart 异步图片及视频。 */ APIMART
}
