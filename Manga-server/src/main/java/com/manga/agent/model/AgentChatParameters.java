package com.manga.agent.model;

import com.manga.agent.model.websearch.ModelWebSearchParameterResolver;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.ModelWebSearchMode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/** 项目助手与各创作岗位共用请求参数。未指定输出长度时沿用所选模型的默认值。 */
@Component
public class AgentChatParameters {
    private final ModelWebSearchParameterResolver webSearch;
    private final int maxOutputTokens;

    public AgentChatParameters(ModelWebSearchParameterResolver webSearch,
                               @Value("${manga.creative.agent.max-output-tokens:0}") int maxOutputTokens) {
        this.webSearch = webSearch;
        this.maxOutputTokens = maxOutputTokens;
    }

    public Map<String, Object> resolve(AiProviderType provider, ModelWebSearchMode mode) {
        var params = new HashMap<String, Object>();
        if (provider == AiProviderType.MINIMAX) params.put("reasoning_split", true);
        else params.putAll(webSearch.resolveBodyParams(provider, mode));
        if (maxOutputTokens > 0) {
            params.put(provider == AiProviderType.OPENAI ? "max_completion_tokens" : "max_tokens", maxOutputTokens);
        }
        return params;
    }
}
