package com.manga.controller;

import com.manga.common.api.ApiResponse;
import com.manga.common.security.SecurityUtils;
import com.manga.dto.ProjectStyleAnchorRequest;
import com.manga.dto.WorldVisualBibleResponse;
import com.manga.dto.WorldVisualBibleUpdateRequest;
import com.manga.service.WorldVisualBibleService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供项目级《世界美术圣经》、场景空间拓扑与项目画风锚点图的查询与维护接口。
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}")
@RequiredArgsConstructor
@Slf4j
public class WorldVisualBibleController {

    /** 世界美术圣经与画风锚点业务服务。 */
    private final WorldVisualBibleService worldVisualBibleService;

    /**
     * 查询项目级《世界美术圣经》、画风锚点图与全部场景空间拓扑。
     *
     * @param projectId 项目主键
     * @return 世界美术圣经完整响应视图
     */
    @GetMapping("/world-visual-bible")
    public ApiResponse<WorldVisualBibleResponse> getWorldVisualBible(@PathVariable @Positive long projectId) {
        return ApiResponse.success(worldVisualBibleService.getWorldVisualBible(projectId, SecurityUtils.requireCurrentUserId()));
    }

    /**
     * 手动保存项目级《世界美术圣经》结构化规范。
     *
     * @param projectId 项目主键
     * @param request 圣经内容更新请求
     * @return 保存后的完整世界美术圣经视图
     */
    @PutMapping("/world-visual-bible")
    public ApiResponse<WorldVisualBibleResponse> updateWorldVisualBible(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody WorldVisualBibleUpdateRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        WorldVisualBibleResponse response = worldVisualBibleService.saveWorldVisualBible(projectId, userId, request);
        log.info("World visual bible saved projectId={} userId={}", projectId, userId);
        return ApiResponse.success(response);
    }

    /**
     * 设置或清空项目级画风锚点图片项。
     *
     * @param projectId 项目主键
     * @param request 画风锚点设置请求
     * @return 更新后的完整世界美术圣经视图
     */
    @PutMapping("/style-anchor")
    public ApiResponse<WorldVisualBibleResponse> setStyleAnchor(
            @PathVariable @Positive long projectId,
            @Valid @RequestBody ProjectStyleAnchorRequest request) {
        long userId = SecurityUtils.requireCurrentUserId();
        WorldVisualBibleResponse response = worldVisualBibleService.setStyleAnchorVisual(projectId, userId, request);
        log.info("Project style anchor changed projectId={} userId={} visualId={}",
                projectId, userId, response.styleAnchorVisualId());
        return ApiResponse.success(response);
    }
}
