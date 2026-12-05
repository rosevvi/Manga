package com.manga.agent.model.websearch;

import com.manga.common.enums.AiProviderType;

import java.util.Map;
import java.util.Set;

/**
 * 供应商级文本模型联网搜索参数构建策略，支持按服务商类型无侵入扩展新协议。
 */
public interface ModelWebSearchStrategy {

    /**
     * 返回当前策略负责自动适配的模型服务商类型集合。
     *
     * @return 不可变的服务商类型集合
     */
    Set<AiProviderType> supportedProviders();

    /**
     * 构造该服务商在 {@code AUTO} 模式下需要注入到请求体顶层的联网搜索扩展参数。
     *
     * @return 不可变的请求体扩展参数映射
     */
    Map<String, Object> buildAutoBodyParams();
}
