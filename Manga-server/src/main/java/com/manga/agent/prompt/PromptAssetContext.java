package com.manga.agent.prompt;

import com.manga.common.enums.ProjectAssetKind;
import com.manga.dto.ProjectAssetContracts;

/**
 * 提示词上下文携带的项目资产完整结构化设定。
 */
public record PromptAssetContext(
        /** 资产类别（角色/场景/道具）。 */
        ProjectAssetKind kind,
        /** 资产结构化设定字段。 */
        ProjectAssetContracts.Fields fields
) {
}
