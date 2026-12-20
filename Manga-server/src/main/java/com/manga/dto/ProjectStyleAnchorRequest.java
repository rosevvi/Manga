package com.manga.dto;

import jakarta.validation.constraints.Positive;

/**
 * 设置或清空项目级画风锚点图片项的请求契约（{@code visualId} 为空表示清除锚点）。
 */
public record ProjectStyleAnchorRequest(
        /** 目标项目内已生成产物的资产图片项主键；传 {@code null} 表示清除当前画风锚点。 */
        @Positive Long visualId
) {
}
