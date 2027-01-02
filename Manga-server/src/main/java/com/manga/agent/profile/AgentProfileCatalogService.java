package com.manga.agent.profile;

import com.manga.agent.model.AgentModelProviderRegistry;
import com.manga.common.enums.AiModelType;
import com.manga.common.exception.BusinessException;
import com.manga.dto.AgentModelPreference;
import com.manga.dto.AgentModelSetting;
import com.manga.entity.AiProviderConfig;
import com.manga.repository.AgentProfileRepository;
import com.manga.repository.AiProviderConfigRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import static com.manga.agent.profile.AgentProfileContracts.CATALOG_LIMIT;

/** 用户可选的对话模型。 */
@Service
@RequiredArgsConstructor
public class AgentProfileCatalogService {
    private final AiProviderConfigRepository configs;
    private final AgentModelProviderRegistry models;
    private final AgentProfileRepository profiles;
    private final AgentProfileDefinitionCodec codec;

    /** 返回用户自有且可用的文本配置，省略端点与密钥。 */
    @Transactional(readOnly = true)
    public List<ModelOption> modelOptions(long userId) {
        Long assigned = configs.agentPreferences(userId).get(AgentProfileKey.MANGA_DIRECTOR.code());
        return textConfigs(userId).stream()
                .map(config -> new ModelOption(config.getId(), config.getName(), config.getDefaultModel(),
                        assigned == null ? Boolean.TRUE.equals(config.getDefaultConfig()) : assigned.equals(config.getId())))
                .toList();
    }

    /** 仅使用当前启用且已发布的岗位，避免把草稿或系统提示词暴露给用户。 */
    @Transactional(readOnly = true)
    public List<AgentModelSetting> modelSettings(long userId) {
        var available = textConfigs(userId);
        var preferences = configs.agentPreferences(userId);
        var active = profiles.profiles(CATALOG_LIMIT).stream()
                .filter(row -> row.getEnabled() && row.getActiveVersion() != null)
                .collect(Collectors.toMap(row -> row.getProfileKey(), row -> row.getActiveVersion()));
        return profiles.latestVersions(CATALOG_LIMIT).stream()
                .filter(version -> version.getVersionNo().equals(active.get(version.getProfileKey())))
                .map(version -> {
                    var definition = codec.read(version.getDefinitionJson());
                    var choices = available.stream().filter(config -> AgentProfilePolicySupport.allowsModel(
                            definition.model(), config.getProviderType(), config.getDefaultModel()))
                            .map(AiProviderConfig::getId).toList();
                    return new AgentModelSetting(version.getProfileKey(), definition.displayName(), definition.description(),
                            preferences.get(version.getProfileKey()), choices);
                }).toList();
    }

    @Transactional
    public AgentModelPreference saveModel(long userId, AgentModelPreference preference) {
        var setting = modelSettings(userId).stream()
                .filter(item -> item.profileKey().equals(preference.profileKey())).findFirst()
                .orElseThrow(() -> new BusinessException(AgentProfileResponseCode.UNAVAILABLE));
        if (preference.configId() != null && !setting.availableConfigIds().contains(preference.configId())) {
            throw new BusinessException(AgentProfileResponseCode.MODEL_UNAVAILABLE);
        }
        configs.saveAgentPreference(userId, preference);
        return preference;
    }

    private List<AiProviderConfig> textConfigs(long userId) {
        var supported = models.supportedTypes();
        return configs.findAllOwnedBy(userId).stream()
                .filter(config -> Boolean.TRUE.equals(config.getEnabled()) && config.getModelType() == AiModelType.TEXT)
                .filter(config -> supported.contains(config.getProviderType()))
                .filter(config -> Objects.nonNull(config.getDefaultModel()) && !config.getDefaultModel().isBlank())
                .filter(config -> !config.getProviderType().apiKeyRequired() || Objects.nonNull(config.getApiKeyCiphertext()))
                .toList();
    }

    /** 对话框所需的最小模型摘要。 */
    public record ModelOption(
            /** 配置主键。 */ Long configId,
            /** 用户配置名称。 */ String name,
            /** 提交给供应商的模型标识。 */ String model,
            boolean assistantDefault
    ) { }
}
