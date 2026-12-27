package com.manga.agent.profile;

import com.manga.agent.model.AgentModelProviderRegistry;
import com.manga.common.enums.AiModelType;
import com.manga.repository.AiProviderConfigRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Objects;

/** 用户可选的对话模型。 */
@Service
@RequiredArgsConstructor
public class AgentProfileCatalogService {
    private final AiProviderConfigRepository configs;
    private final AgentModelProviderRegistry models;

    /** 返回用户自有且可用的文本配置，省略端点与密钥。 */
    @Transactional(readOnly = true)
    public List<ModelOption> modelOptions(long userId) {
        var supported = models.supportedTypes();
        return configs.findAllOwnedBy(userId).stream()
                .filter(config -> Boolean.TRUE.equals(config.getEnabled()) && config.getModelType() == AiModelType.TEXT)
                .filter(config -> supported.contains(config.getProviderType()))
                .filter(config -> Objects.nonNull(config.getDefaultModel()) && !config.getDefaultModel().isBlank())
                .filter(config -> !config.getProviderType().apiKeyRequired() || Objects.nonNull(config.getApiKeyCiphertext()))
                .map(config -> new ModelOption(config.getId(), config.getName(), config.getDefaultModel()))
                .toList();
    }

    /** 对话框所需的最小模型摘要。 */
    public record ModelOption(
            /** 配置主键。 */ Long configId,
            /** 用户配置名称。 */ String name,
            /** 提交给供应商的模型标识。 */ String model
    ) { }
}
