package com.manga.agent.capability;

import java.util.function.BiFunction;

/** 将指定版本的工具契约与 Java 执行入口绑定。 */
record VersionedAgentCapability(
        /** 与 Blueprint 绑定的工具契约。 */
        CapabilityDescriptor descriptor,
        /** 对应的 Java 执行入口。 */
        BiFunction<CapabilityCommand, AgentRuntimeContext, CapabilityResult> invocation
) implements MangaAgentCapability {

    /** 使用对应版本的入口执行工具调用。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        return invocation.apply(command, context);
    }
}
