package com.manga.agent.blueprint;

import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.profile.AgentProfileKey;

import java.util.Map;
import java.util.Objects;

/**
 * 描述编译 Agent Blueprint 所需的稳定选择参数。
 */
public record AgentBlueprintCompileRequest(
        /** 用于查找用户模型配置的认证用户主键，不写入 Blueprint。 */
        long userId,
        /** 内置操作绑定。 */
        AgentProfileKey profileKey,
        /** 本次 Run 允许的最高业务权限。 */
        AgentPermissionPolicy permissionPolicy,
        /** 本次指定的模型配置。为空时依次使用岗位设置和账号默认文本模型。 */
        Long modelConfigId,
        /** 不含用户或项目请求数据的稳定模板变量。 */
        Map<String, String> stableVariables
) {

    /** 固化稳定变量并将空值规范为空 Map。 */
    public AgentBlueprintCompileRequest {
        stableVariables = Objects.isNull(stableVariables) ? Map.of() : Map.copyOf(stableVariables);
    }
}
