package com.manga.dto;

import com.manga.common.enums.AssetReferenceRole;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * 资产图片引用单条记录，明确绑定被引用图片项主键及其作用角色（主体一致 / 画风锚点 / 场景联动）。
 */
public record AssetVisualReferenceItem(
        /** 被引用的同项目资产图片项主键。 */
        @NotNull @Positive Long referenceVisualId,
        /** 参考图作用角色；请求省略时由服务端按同资产/跨资产来源推导默认值。 */
        AssetReferenceRole role
) {
}
