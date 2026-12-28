package com.manga.agent.model.websearch;

import com.manga.agent.blueprint.ModelSnapshot;
import com.manga.agent.model.AgentChatParameters;
import com.manga.agent.model.OpenAiCompatibleChatModelProvider;
import com.manga.agent.model.OwnedChatModel;
import com.manga.common.constant.ModelWebSearchConstants;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.ModelCallTimeout;
import com.manga.common.enums.ModelWebSearchMode;
import com.manga.entity.AiProviderConfig;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 验证文本模型联网搜索策略解析及 OpenAI 兼容模型请求体扩展参数注入。
 */
class ModelWebSearchParameterResolverTests {

    private final ModelWebSearchParameterResolver resolver = ModelWebSearchParameterResolver.defaults();

    @Test
    void shouldReturnEmptyParamsWhenDisabledOrNull() {
        assertThat(resolver.resolveBodyParams(AiProviderType.OPENAI, null)).isEmpty();
        assertThat(resolver.resolveBodyParams(AiProviderType.DASHSCOPE, ModelWebSearchMode.DISABLED)).isEmpty();
    }

    @Test
    void shouldSelectProviderSpecificParamsInAutoMode() {
        assertThat(resolver.resolveBodyParams(AiProviderType.DASHSCOPE, ModelWebSearchMode.AUTO))
                .containsEntry(ModelWebSearchConstants.PARAM_ENABLE_SEARCH, Boolean.TRUE);
        assertThat(resolver.resolveBodyParams(AiProviderType.OPENAI, ModelWebSearchMode.AUTO))
                .containsKey(ModelWebSearchConstants.PARAM_WEB_SEARCH_OPTIONS);
        assertThat(resolver.resolveBodyParams(AiProviderType.NEWAPI, ModelWebSearchMode.AUTO))
                .containsKey(ModelWebSearchConstants.PARAM_WEB_SEARCH_OPTIONS);
    }

    @Test
    void shouldHonorExplicitWebSearchModeOverridesAcrossProviders() {
        assertThat(resolver.resolveBodyParams(AiProviderType.DASHSCOPE, ModelWebSearchMode.OPENAI_WEB_SEARCH_OPTIONS))
                .containsKey(ModelWebSearchConstants.PARAM_WEB_SEARCH_OPTIONS)
                .doesNotContainKey(ModelWebSearchConstants.PARAM_ENABLE_SEARCH);
        assertThat(resolver.resolveBodyParams(AiProviderType.OPENAI_COMPATIBLE, ModelWebSearchMode.ENABLE_SEARCH_FLAG))
                .containsEntry(ModelWebSearchConstants.PARAM_ENABLE_SEARCH, Boolean.TRUE)
                .doesNotContainKey(ModelWebSearchConstants.PARAM_WEB_SEARCH_OPTIONS);
    }

    @Test
    void shouldRejectDuplicateProviderRegistration() {
        ModelWebSearchStrategy duplicate = new ModelWebSearchStrategy() {
            @Override
            public Set<AiProviderType> supportedProviders() {
                return Set.of(AiProviderType.DASHSCOPE);
            }

            @Override
            public Map<String, Object> buildAutoBodyParams() {
                return Map.of();
            }
        };
        assertThatThrownBy(() -> new ModelWebSearchParameterResolver(
                List.of(new DashScopeWebSearchStrategy(), duplicate)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("DASHSCOPE");
    }

    @Test
    void shouldAttachWebSearchAdditionalBodyParamsToOpenAiChatModel() {
        OpenAiCompatibleChatModelProvider provider = new OpenAiCompatibleChatModelProvider(new AgentChatParameters(resolver, 16384));
        AiProviderConfig config = AiProviderConfig.builder()
                .id(10L)
                .providerType(AiProviderType.DASHSCOPE)
                .baseUrl("https://dashscope.aliyuncs.com/compatible-mode/v1")
                .defaultModel("qwen-max")
                .webSearchMode(ModelWebSearchMode.AUTO)
                .enabled(true)
                .build();
        ModelSnapshot snapshot = new ModelSnapshot(
                10L,
                AiProviderType.DASHSCOPE,
                "https://dashscope.aliyuncs.com/compatible-mode/v1",
                "qwen-max",
                "fingerprint",
                32768,
                ModelCallTimeout.MINUTES_30,
                ModelWebSearchMode.AUTO);

        try (OwnedChatModel owned = provider.create(config, snapshot, "sk-test", null)) {
            OpenAIChatModel chatModel = (OpenAIChatModel) owned.model();
            GenerateOptions options = (GenerateOptions) ReflectionTestUtils.getField(chatModel, "configuredOptions");
            assertThat(options).isNotNull();
            assertThat(options.getAdditionalBodyParams())
                    .containsEntry(ModelWebSearchConstants.PARAM_ENABLE_SEARCH, Boolean.TRUE)
                    .containsEntry("max_tokens", 16384);
        }
    }
}
