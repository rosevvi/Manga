package com.manga.controller;

import com.manga.common.api.ApiResponse;
import com.manga.common.constant.OpenApiConstants;
import com.manga.common.constant.SecurityExpressionConstants;
import com.manga.common.security.SecurityUtils;
import com.manga.dto.ArtStylePresetRequest;
import com.manga.dto.ArtStylePresetResponse;
import com.manga.service.ArtStylePresetService;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/admin/system-config/art-styles")
@PreAuthorize(SecurityExpressionConstants.HAS_ADMIN_ROLE)
@SecurityRequirement(name = OpenApiConstants.BEARER_AUTH_SCHEME)
@Tag(name = "系统配置", description = "管理项目可选的画面媒介")
public class AdminSystemConfigController {
    private final ArtStylePresetService presets;

    @GetMapping
    public ApiResponse<List<ArtStylePresetResponse>> list() {
        return ApiResponse.success(presets.list());
    }

    @PostMapping
    public ApiResponse<ArtStylePresetResponse> create(@Valid @RequestBody ArtStylePresetRequest input) {
        return ApiResponse.success(presets.save(null, input, SecurityUtils.requireCurrentUserId()));
    }

    @PutMapping("/{key}")
    public ApiResponse<ArtStylePresetResponse> update(@PathVariable String key,
                                                      @Valid @RequestBody ArtStylePresetRequest input) {
        return ApiResponse.success(presets.save(key, input, SecurityUtils.requireCurrentUserId()));
    }

    @DeleteMapping("/{key}")
    public ApiResponse<Void> delete(@PathVariable String key) {
        presets.delete(key);
        return ApiResponse.success(null);
    }
}
