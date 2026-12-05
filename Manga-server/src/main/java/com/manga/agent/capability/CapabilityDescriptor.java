package com.manga.agent.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.domain.AgentPermissionPolicy;

import java.util.Map;
import java.util.function.Supplier;

/**
 * 固化一个 Agent Capability 的可验证工具契约。
 */
public record CapabilityDescriptor(
        /** 能力的稳定机器名称。 */
        CapabilityName name,
        /** 提供给模型的能力说明。 */
        String description,
        /** 按需提供工具输入 Schema。 */
        Supplier<JsonNode> schemaSource,
        /** 规范化输入 Schema 的 SHA-256 指纹。 */
        String schemaSha256,
        /** 能力是否保证不修改业务状态。 */
        boolean readOnly,
        /** 能力实现是否允许不同会话并发调用。 */
        boolean concurrencySafe,
        /** 调用能力要求的最低业务权限。 */
        AgentPermissionPolicy requiredPermission,
        /** 能力实现语义版本。 */
        long implementationVersion,
        /** 随包发布的字段说明，按 Schema 中的 JSON Pointer 定位。 */
        Map<String, String> fieldDescriptions
) {
    /** 构造已经载入 Schema 的工具描述。 */
    public CapabilityDescriptor(CapabilityName name, String description, JsonNode inputSchema, String schemaSha256,
            boolean readOnly, boolean concurrencySafe, AgentPermissionPolicy requiredPermission, long implementationVersion) {
        this(name, description, () -> inputSchema, schemaSha256, readOnly, concurrencySafe, requiredPermission,
                implementationVersion, Map.of());
    }

    /** 读取当前描述绑定的精确 Schema。 */
    public JsonNode inputSchema() {
        return schemaSource.get();
    }

    /** 绑定权限和并发策略。 */
    public CapabilityDescriptor withPolicy(boolean readOnly, boolean concurrencySafe, AgentPermissionPolicy permission) {
        return new CapabilityDescriptor(name, description, schemaSource, schemaSha256, readOnly, concurrencySafe,
                permission, implementationVersion, fieldDescriptions);
    }
}
