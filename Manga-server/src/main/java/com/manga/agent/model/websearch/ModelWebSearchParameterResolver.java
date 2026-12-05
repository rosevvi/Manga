package com.manga.agent.model.websearch;

import com.manga.common.constant.ModelWebSearchConstants;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.ModelWebSearchMode;
import org.springframework.stereotype.Component;

import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 根据模型服务商类型与用户选择的联网模式，解析需要附加到对话请求体的联网搜索参数。
 */
@Component
public class ModelWebSearchParameterResolver {

    /** 重复注册同一服务商策略时的错误提示模板。 */
    private static final String DUPLICATE_STRATEGY_MESSAGE = "重复注册了模型联网搜索策略，服务商=%s";

    /** 按服务商类型索引的自动联网参数策略表。 */
    private final Map<AiProviderType, ModelWebSearchStrategy> strategiesByProvider;

    /**
     * 注册所有服务商联网搜索策略并校验服务商归属唯一性。
     *
     * @param strategies Spring 容器中发现的全部联网搜索策略实现
     */
    public ModelWebSearchParameterResolver(List<ModelWebSearchStrategy> strategies) {
        EnumMap<AiProviderType, ModelWebSearchStrategy> indexed = new EnumMap<>(AiProviderType.class);
        if (Objects.nonNull(strategies)) {
            for (ModelWebSearchStrategy strategy : strategies) {
                for (AiProviderType provider : strategy.supportedProviders()) {
                    if (Objects.nonNull(indexed.put(provider, strategy))) {
                        throw new IllegalStateException(DUPLICATE_STRATEGY_MESSAGE.formatted(provider));
                    }
                }
            }
        }
        this.strategiesByProvider = Collections.unmodifiableMap(indexed);
    }

    /**
     * 构造包含默认内置策略的解析器，供非 Spring 测试或默认构造路径复用。
     *
     * @return 预注册内置策略的解析器实例
     */
    public static ModelWebSearchParameterResolver defaults() {
        return new ModelWebSearchParameterResolver(List.of(
                new DashScopeWebSearchStrategy(),
                new OpenAiWebSearchStrategy()));
    }

    /**
     * 按服务商类型和联网搜索模式解析应注入请求体顶层的扩展参数。
     *
     * @param providerType 模型服务商类型
     * @param mode 用户配置的联网搜索模式，为 {@code null} 时按关闭处理
     * @return 不可变的请求体扩展参数映射，未开启联网时返回空映射
     */
    public Map<String, Object> resolveBodyParams(AiProviderType providerType, ModelWebSearchMode mode) {
        ModelWebSearchMode resolvedMode = ModelWebSearchMode.resolve(mode);
        return switch (resolvedMode) {
            case DISABLED -> Map.of();
            case OPENAI_WEB_SEARCH_OPTIONS -> ModelWebSearchConstants.OPENAI_WEB_SEARCH_BODY;
            case ENABLE_SEARCH_FLAG -> ModelWebSearchConstants.ENABLE_SEARCH_FLAG_BODY;
            case AUTO -> resolveAutoParams(providerType);
        };
    }

    /** 在 AUTO 模式下委托对应服务商策略构造参数，未注册策略时回退到 OpenAI 标准参数。 */
    private Map<String, Object> resolveAutoParams(AiProviderType providerType) {
        if (Objects.isNull(providerType)) {
            return ModelWebSearchConstants.OPENAI_WEB_SEARCH_BODY;
        }
        ModelWebSearchStrategy strategy = strategiesByProvider.get(providerType);
        return Objects.isNull(strategy)
                ? ModelWebSearchConstants.OPENAI_WEB_SEARCH_BODY
                : strategy.buildAutoBodyParams();
    }
}
