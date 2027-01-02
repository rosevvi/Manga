package com.manga.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.manga.dto.AgentModelPreference;
import com.manga.entity.AiProviderConfig;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Map;

/** 定义用户 AI 服务配置的数据访问契约。 */
public interface AiProviderConfigMapper extends BaseMapper<AiProviderConfig> {

    /** 只读取已注册供应商声明支持的模型类型，在映射枚举前过滤。 */
    List<AiProviderConfig> findSupported(
            @Param("ownerUserId") Long ownerUserId,
            @Param("configId") Long configId,
            @Param("defaultText") boolean defaultText,
            @Param("providers") Map<AiModelType, List<AiProviderType>> providers);

    List<AgentModelPreference> agentPreferences(@Param("userId") long userId, @Param("profileKey") String profileKey);

    void setAgentModel(@Param("userId") long userId, @Param("profileKey") String profileKey, @Param("configId") long configId);

    void resetAgentModel(@Param("userId") long userId, @Param("profileKey") String profileKey);

    void clearAgentModels(@Param("userId") long userId, @Param("configId") long configId);

    /** 统计用户同名的AI 服务配置数量。 */
    int countOwnedByName(
            @Param("ownerUserId") long ownerUserId,
            @Param("name") String name,
            @Param("excludedConfigId") Long excludedConfigId);

    /** 更新用户拥有的AI 服务配置。 */
    int updateOwned(@Param("config") AiProviderConfig config, @Param("ownerUserId") long ownerUserId);

    /** 清除用户AI 服务配置的默认标记。 */
    int clearDefault(@Param("ownerUserId") long ownerUserId, @Param("modelType") AiModelType modelType, @Param("actor") String actor);

    /** 设置用户默认的AI 服务配置。 */
    int setDefault(
            @Param("configId") long configId,
            @Param("ownerUserId") long ownerUserId,
            @Param("actor") String actor);
}
