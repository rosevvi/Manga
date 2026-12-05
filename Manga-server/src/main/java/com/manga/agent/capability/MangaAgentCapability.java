package com.manga.agent.capability;

import java.util.List;

/**
 * 定义 Manga 业务能力到 Agent 工具的稳定适配边界。
 */
public interface MangaAgentCapability {

    /** 返回用于 Blueprint 校验和 Toolkit 注册的能力描述。 */
    CapabilityDescriptor descriptor();

    /** 显式提供可以恢复的旧工具契约，供冻结快照按原版本调用。 */
    default List<MangaAgentCapability> legacyVersions() {
        return List.of();
    }

    /** 在显式运行时上下文中执行能力。 */
    CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context);
}
