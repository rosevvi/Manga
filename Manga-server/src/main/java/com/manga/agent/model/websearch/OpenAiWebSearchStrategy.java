package com.manga.agent.model.websearch;

import com.manga.common.constant.ModelWebSearchConstants;
import com.manga.common.enums.AiProviderType;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Set;

/**
 * OpenAI 及 OpenAI 兼容网关的默认联网搜索参数策略。
 */
@Component
public class OpenAiWebSearchStrategy implements ModelWebSearchStrategy {

    /** 当前策略适用的服务商集合。 */
    private static final Set<AiProviderType> SUPPORTED_PROVIDERS = Set.of(
            AiProviderType.OPENAI,
            AiProviderType.OPENAI_COMPATIBLE,
            AiProviderType.DEEPSEEK,
            AiProviderType.VOLCENGINE,
            AiProviderType.NEWAPI,
            AiProviderType.CUSTOM
    );

    /** 返回采用 OpenAI 标准联网搜索参数的服务商集合。 */
    @Override
    public Set<AiProviderType> supportedProviders() {
        return SUPPORTED_PROVIDERS;
    }

    /** 返回 OpenAI Chat Completions 标准的 {@code web_search_options: {}} 参数。 */
    @Override
    public Map<String, Object> buildAutoBodyParams() {
        return ModelWebSearchConstants.OPENAI_WEB_SEARCH_BODY;
    }
}
