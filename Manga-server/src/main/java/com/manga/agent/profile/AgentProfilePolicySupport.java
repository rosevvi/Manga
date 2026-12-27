package com.manga.agent.profile;

import com.manga.agent.blueprint.ModelSnapshot;
import com.manga.common.exception.BusinessException;
import java.util.Objects;

/** 模型与入口策略的纯领域检查，不依赖能力注册表，避免编译器依赖环。 */
public final class AgentProfilePolicySupport {
    /** 会话入口使用项目管理助手。 */
    public static boolean rootSelectable(AgentProfile profile) {
        return profile.key() == AgentProfileKey.MANGA_DIRECTOR;
    }

    /** 校验模型选择范围。 */
    public static void requireModel(AgentModelPolicy policy, ModelSnapshot model) {
        if (Objects.isNull(policy)) return;
        if ((!policy.providers().isEmpty() && !policy.providers().contains(model.providerType()))
                || (!policy.models().isEmpty() && !policy.models().contains(model.modelName()))) {
            throw new BusinessException(AgentProfileResponseCode.INVALID);
        }
    }
    private AgentProfilePolicySupport() { }
}
