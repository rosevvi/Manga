package com.manga.agent.capability;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.blueprint.CapabilityManifest;

/** 管理员读取或发布的工具 Schema 快照。 */
public record CapabilitySchemaResponse(
        /** Schema 所属的工具和精确版本。 */ CapabilityManifest manifest,
        /** 提供给模型的参数定义。 */ JsonNode inputSchema
) {
}
