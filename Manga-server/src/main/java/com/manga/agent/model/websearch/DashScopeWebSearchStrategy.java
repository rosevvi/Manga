package com.manga.agent.model.websearch;

import com.manga.common.constant.ModelWebSearchConstants;
import com.manga.common.enums.AiProviderType;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * 阿里云百炼（DashScope）OpenAI 兼容接口的联网搜索参数策略。
 */
@Component
public class DashScopeWebSearchStrategy implements ModelWebSearchStrategy {

    /** 当前策略适用的服务商集合。 */
    private static final Set<AiProviderType> SUPPORTED_PROVIDERS = Set.of(AiProviderType.DASHSCOPE);

    /** 返回阿里云百炼服务商类型。 */
    @Override
    public Set<AiProviderType> supportedProviders() {
        return SUPPORTED_PROVIDERS;
    }

    /** 返回 DashScope 兼容协议要求的 {@code enable_search: true} 请求体参数。 */
    @Override
    public Map<String, Object> buildAutoBodyParams() {
        return ModelWebSearchConstants.ENABLE_SEARCH_FLAG_BODY;
    }
}
