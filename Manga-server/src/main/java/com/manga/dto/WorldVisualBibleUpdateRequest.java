package com.manga.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * 手动保存项目级《世界美术圣经》的请求契约。
 */
public record WorldVisualBibleUpdateRequest(
        /** 完整的世界美术圣经 5 维规范。 */
        @NotNull @Valid WorldVisualBible bible
) {
}
