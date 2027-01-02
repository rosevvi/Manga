package com.manga.agent.model;

import com.manga.agent.blueprint.ModelSnapshot;
import com.manga.agent.domain.CreativeRuntimeMessages;
import com.manga.agent.model.websearch.ModelWebSearchParameterResolver;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import com.manga.entity.AiProviderConfig;
import com.manga.integration.ai.AgnesEndpoint;
import com.manga.integration.ai.ApiMartEndpoint;
import com.manga.integration.ai.MiniMaxEndpoint;
import io.agentscope.core.model.GenerateOptions;
import io.agentscope.core.model.transport.ProxyConfig;
import io.agentscope.core.model.transport.ProxyType;
import io.agentscope.extensions.model.openai.OpenAIChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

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
            AiProviderType.AGNES,
            AiProviderType.DEEPSEEK,
            AiProviderType.MINIMAX,
            AiProviderType.APIMART,
            AiProviderType.DASHSCOPE,
            AiProviderType.VOLCENGINE,
            AiProviderType.NEWAPI,
            AiProviderType.CUSTOM
    );

    private final AgentChatParameters parameters;

    public OpenAiCompatibleChatModelProvider() {
        this(new AgentChatParameters(ModelWebSearchParameterResolver.defaults(), 0));
    }

    @Autowired
    public OpenAiCompatibleChatModelProvider(AgentChatParameters parameters) {
        this.parameters = parameters;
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
        var body = parameters.resolve(snapshot.providerType(), snapshot.webSearchMode());
        if (!body.isEmpty()) {
            builder.generateOptions(GenerateOptions.builder().additionalBodyParams(body).build());
        }
        ProxyConfig proxy = proxy(config, proxyPassword);
        if (Objects.nonNull(proxy)) {
            builder.proxy(proxy);
        }
        return new OwnedChatModel(builder.build());
    }

    /** 按服务商协议规范化对话基础地址。 */
    private String resolveChatBaseUrl(ModelSnapshot snapshot) {
        return switch (snapshot.providerType()) {
            case AGNES -> AgnesEndpoint.versionedBaseUrl(snapshot.baseUrl());
            case MINIMAX -> MiniMaxEndpoint.v1BaseUrl(snapshot.baseUrl());
            case APIMART -> ApiMartEndpoint.versionedBaseUrl(snapshot.baseUrl());
            default -> snapshot.baseUrl();
        };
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
