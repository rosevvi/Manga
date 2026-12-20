package com.manga.agent.model;

import com.manga.agent.blueprint.ModelSnapshot;
import com.manga.agent.domain.CreativeRuntimeMessages;
import com.manga.agent.model.websearch.ModelWebSearchParameterResolver;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import com.manga.entity.AiProviderConfig;
import com.manga.integration.ai.ApiMartEndpoint;
import com.manga.integration.ai.MiniMaxEndpoint;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.transport.ProxyConfig;
import io.agentscope.core.model.transport.ProxyType;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 创建 OpenAI Chat Completions 兼容协议的 AgentScope 流式模型，并按配置按需注入联网搜索参数。
 */
@Component
public class OpenAiCompatibleChatModelProvider implements AgentChatModelProvider {

    /** 当前协议适配器支持的文本模型服务商集合。 */
    private static final Set<AiProviderType> SUPPORTED_TYPES = Set.of(
            AiProviderType.OPENAI,
            AiProviderType.OPENAI_COMPATIBLE,
            AiProviderType.DEEPSEEK,
            AiProviderType.MINIMAX,
            AiProviderType.APIMART,
            AiProviderType.DASHSCOPE,
            AiProviderType.VOLCENGINE,
            AiProviderType.NEWAPI,
            AiProviderType.CUSTOM
    );

    /** 供应商级联网搜索请求体参数解析器。 */
    private final ModelWebSearchParameterResolver webSearchParameterResolver;

    /**
     * 使用默认内置联网策略构造协议适配器，兼容直接实例化的单元测试。
     */
    public OpenAiCompatibleChatModelProvider() {
        this(ModelWebSearchParameterResolver.defaults());
    }

    /**
     * 注入可扩展的联网搜索参数解析器。
     *
     * @param webSearchParameterResolver 联网搜索参数解析器
     */
    @Autowired
    public OpenAiCompatibleChatModelProvider(ModelWebSearchParameterResolver webSearchParameterResolver) {
        this.webSearchParameterResolver = Objects.requireNonNull(webSearchParameterResolver);
    }

    /** 返回当前协议适配器支持的服务商类型集合。 */
    @Override
    public Set<AiProviderType> supportedTypes() {
        return SUPPORTED_TYPES;
    }

    /** 创建启用流式输出、原生工具结构化输出及可选联网搜索参数的模型。 */
    @Override
    public OwnedChatModel create(
            AiProviderConfig config,
            ModelSnapshot snapshot,
            String apiKey,
            String proxyPassword) {
        if (config.getProviderType().apiKeyRequired()
                && (Objects.isNull(apiKey) || apiKey.isBlank())) {
            throw new IllegalStateException(CreativeRuntimeMessages.AGENT_MODEL_API_KEY_REQUIRED);
        }
        OpenAIChatModel.Builder builder = OpenAIChatModel.builder()
                .apiKey(Objects.isNull(apiKey) ? "" : apiKey)
                .modelName(snapshot.modelName())
                .baseUrl(resolveChatBaseUrl(snapshot))
                .contextWindowSize(snapshot.contextWindow())
                .nativeStructuredOutputWithTools(true)
                .stream(true);
        Map<String, Object> webSearchBodyParams = webSearchParameterResolver.resolveBodyParams(
                snapshot.providerType(), snapshot.webSearchMode());
        if (snapshot.providerType() == AiProviderType.MINIMAX) {
            // 分离思考与正文，避免结构化草稿混入 <think> 文本。
            builder.generateOptions(GenerateOptions.builder()
                    .additionalBodyParams(Map.of("reasoning_split", true)).build());
        } else if (!webSearchBodyParams.isEmpty()) {
            builder.generateOptions(GenerateOptions.builder()
                    .additionalBodyParams(webSearchBodyParams)
                    .build());
        }
        ProxyConfig proxy = proxy(config, proxyPassword);
        if (Objects.nonNull(proxy)) {
            builder.proxy(proxy);
        }
        return new OwnedChatModel(builder.build());
    }

    /** 按服务商协议规范化对话基础地址，确保 MiniMax 与 APIMart 均解析为标准 /v1 端点。 */
    private String resolveChatBaseUrl(ModelSnapshot snapshot) {
        if (snapshot.providerType() == AiProviderType.MINIMAX) {
            return MiniMaxEndpoint.v1BaseUrl(snapshot.baseUrl());
        }
        if (snapshot.providerType() == AiProviderType.APIMART) {
            return ApiMartEndpoint.versionedBaseUrl(snapshot.baseUrl());
        }
        return snapshot.baseUrl();
    }

    /** 将平台代理设置转换为 AgentScope 网络代理。 */
    private ProxyConfig proxy(AiProviderConfig config, String proxyPassword) {
        AiProxyType proxyType = AiProxyType.normalize(config.getProxyType());
        if (!proxyType.enabled()) {
            return null;
        }
        ProxyConfig.Builder builder = ProxyConfig.builder()
                .type(proxyType == AiProxyType.HTTP ? ProxyType.HTTP : ProxyType.SOCKS5)
                .host(config.getProxyHost())
                .port(config.getProxyPort());
        if (Objects.nonNull(config.getProxyUsername()) && !config.getProxyUsername().isBlank()) {
            builder.username(config.getProxyUsername()).password(proxyPassword);
        }
        return builder.build();
    }
}
