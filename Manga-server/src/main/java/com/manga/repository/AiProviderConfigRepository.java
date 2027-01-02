package com.manga.repository;

import com.manga.agent.profile.AgentProfileKey;
import com.manga.common.constant.ExceptionMessageConstants;
import com.manga.dto.AgentModelPreference;
import com.manga.entity.AiProviderConfig;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.mapper.AiProviderConfigMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.Optional;

/** 使用 MyBatis-Plus 持久化用户 AI 服务配置。 */
@Repository
@RequiredArgsConstructor
public class AiProviderConfigRepository {

    private static final Map<AiModelType, List<AiProviderType>> PROVIDERS = Arrays.stream(AiModelType.values())
            .collect(Collectors.toUnmodifiableMap(Function.identity(), model -> Arrays.stream(AiProviderType.values())
                    .filter(provider -> provider.capabilities().contains(model.name())).toList()));

    private final AiProviderConfigMapper aiProviderConfigMapper;

    /** 查询用户拥有的 AI 服务配置列表。 */
    public List<AiProviderConfig> findAllOwnedBy(long ownerUserId) {
        return aiProviderConfigMapper.findSupported(ownerUserId, null, false, PROVIDERS);
    }

    /** 按 ID 查询用户拥有的 AI 服务配置。 */
    public Optional<AiProviderConfig> findOwnedById(long configId, long ownerUserId) {
        return aiProviderConfigMapper.findSupported(ownerUserId, configId, false, PROVIDERS).stream().findFirst();
    }

    /** 运行时按 Blueprint 中已固化的全局配置主键查询模型配置。 */
    public Optional<AiProviderConfig> findById(long configId) {
        return aiProviderConfigMapper.findSupported(null, configId, false, PROVIDERS).stream().findFirst();
    }

    /** 查询用户默认的 AI 服务配置。 */
    public Optional<AiProviderConfig> findDefaultOwnedBy(long ownerUserId) {
        return aiProviderConfigMapper.findSupported(ownerUserId, null, true, PROVIDERS).stream().findFirst();
    }

    /** 每次发起新调用时解析岗位偏好，未指定时跟随用户当前的默认文本模型。 */
    public Optional<AiProviderConfig> findForAgent(long userId, AgentProfileKey key) {
        var preferences = aiProviderConfigMapper.agentPreferences(userId, key.code());
        if (preferences.isEmpty()) return findDefaultOwnedBy(userId);
        return findOwnedById(preferences.getFirst().configId(), userId)
                .filter(config -> Boolean.TRUE.equals(config.getEnabled()) && config.getModelType() == AiModelType.TEXT)
                .or(() -> findDefaultOwnedBy(userId));
    }

    public Map<String, Long> agentPreferences(long userId) {
        return aiProviderConfigMapper.agentPreferences(userId, null).stream()
                .collect(Collectors.toMap(AgentModelPreference::profileKey, AgentModelPreference::configId));
    }

    public void saveAgentPreference(long userId, AgentModelPreference preference) {
        if (preference.configId() == null) {
            aiProviderConfigMapper.resetAgentModel(userId, preference.profileKey());
        } else {
            aiProviderConfigMapper.setAgentModel(userId, preference.profileKey(), preference.configId());
        }
    }

    /** 判断用户是否存在同名 AI 服务配置。 */
    public boolean existsOwnedByName(long ownerUserId, String name, Long excludedConfigId) {
        return aiProviderConfigMapper.countOwnedByName(ownerUserId, name, excludedConfigId) > 0;
    }

    /** 创建 AI 服务配置。 */
    public AiProviderConfig create(AiProviderConfig config) {
        aiProviderConfigMapper.insert(config);
        if (config.getId() == null) {
            throw new IllegalStateException(ExceptionMessageConstants.GENERATED_AI_PROVIDER_CONFIG_ID_UNAVAILABLE);
        }
        return config;
    }

    /** 更新 AI 服务配置。 */
    public void update(AiProviderConfig config, long ownerUserId) {
        aiProviderConfigMapper.updateOwned(config, ownerUserId);
        if (!Boolean.TRUE.equals(config.getEnabled()) || config.getModelType() != AiModelType.TEXT) {
            aiProviderConfigMapper.clearAgentModels(ownerUserId, config.getId());
        }
    }

    /** 删除 AI 服务配置。 */
    public void delete(long configId) {
        aiProviderConfigMapper.deleteById(configId);
    }

    /** 清除用户 AI 服务配置的默认标记。 */
    public void clearDefault(long ownerUserId, AiModelType modelType, String actor) {
        aiProviderConfigMapper.clearDefault(ownerUserId, modelType, actor);
    }

    /** 设置用户默认的 AI 服务配置。 */
    public void setDefault(long configId, long ownerUserId, String actor) {
        aiProviderConfigMapper.setDefault(configId, ownerUserId, actor);
    }
}
