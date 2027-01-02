package com.manga.controller;

import com.manga.agent.profile.AgentProfileCatalogService;
import com.manga.agent.profile.AgentProfileContracts;
import com.manga.common.api.ApiResponse;
import com.manga.dto.AgentModelPreference;
import com.manga.dto.AgentModelSetting;
import jakarta.validation.Valid;
import com.manga.common.security.SecurityUtils;
import com.manga.common.constant.OpenApiConstants;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import java.util.List;

/** 登录用户的对话模型列表。 */
@RestController
@RequiredArgsConstructor
@Slf4j
@RequestMapping(AgentProfileContracts.CATALOG_PATH)
@SecurityRequirement(name = OpenApiConstants.BEARER_AUTH_SCHEME)
@Tag(name = "Agent Catalog", description = "当前可选的对话模型")
public class AgentProfileController {
    private final AgentProfileCatalogService catalog;

    @GetMapping("/model-settings")
    @Operation(summary = "查询当前账号的 Agent 模型设置")
    public ApiResponse<List<AgentModelSetting>> modelSettings() {
        return ApiResponse.success(catalog.modelSettings(SecurityUtils.requireCurrentUserId()));
    }

    @PutMapping("/model-settings")
    @Operation(summary = "设置单个 Agent 的文本模型，传空值恢复跟随默认")
    public ApiResponse<AgentModelPreference> saveModel(@RequestBody @Valid AgentModelPreference preference) {
        return ApiResponse.success(catalog.saveModel(SecurityUtils.requireCurrentUserId(), preference));
    }

    /** 读取当前登录用户的对话模型选项。 */
    @GetMapping("/model-options")
    @Operation(summary = "查询可选对话模型", description = "仅返回当前用户启用且受支持的文本模型配置摘要。")
    public ApiResponse<List<AgentProfileCatalogService.ModelOption>> modelOptions() {
        long userId = SecurityUtils.requireCurrentUserId();
        var items = catalog.modelOptions(userId);
        log.debug("Agent model options userId={} count={}", userId, items.size());
        return ApiResponse.success(items);
    }
}
