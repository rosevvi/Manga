package com.manga.controller;

import com.manga.common.api.ApiResponse;
import com.manga.common.security.SecurityUtils;
import com.manga.dto.AssetVariantEdit;
import com.manga.dto.AssetVariantView;
import com.manga.service.AssetDesignService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AssetVariantController {
    private final AssetDesignService designs;

    @PutMapping("/api/v1/projects/{projectId}/assets/{assetId}/variants/{variantId}")
    public ApiResponse<AssetVariantView> edit(@PathVariable long projectId, @PathVariable long assetId,
                                            @PathVariable long variantId, @Valid @RequestBody AssetVariantEdit edit) {
        return ApiResponse.success(designs.edit(projectId, assetId, variantId, SecurityUtils.requireCurrentUserId(), edit));
    }
}
