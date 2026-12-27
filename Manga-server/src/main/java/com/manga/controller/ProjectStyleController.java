package com.manga.controller;

import com.manga.common.api.ApiResponse;
import com.manga.common.security.SecurityUtils;
import com.manga.service.ProjectService;
import com.manga.service.art.StyleBoard;
import com.manga.service.art.StyleComparison;
import com.manga.service.art.StyleHistory;
import com.manga.service.art.StyleInspection;
import com.manga.service.art.StyleReview;
import com.manga.service.art.StyleSelection;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/projects/{projectId}/studio/style")
public class ProjectStyleController {
    private final ProjectService projects;
    private final StyleHistory history;
    private final StyleInspection inspection;

    @GetMapping("/editions")
    public ApiResponse<StyleBoard> editions(@PathVariable long projectId) {
        return ApiResponse.success(history.board(projects.requireAccessibleProject(projectId, SecurityUtils.requireCurrentUserId())));
    }

    @PostMapping("/editions")
    public ApiResponse<StyleBoard> confirm(@PathVariable long projectId, @RequestBody StyleSelection request) {
        var project = projects.requireOwnedProject(projectId, SecurityUtils.requireCurrentUserId());
        history.confirm(project, request);
        return ApiResponse.success(history.board(project));
    }

    @PostMapping("/review")
    public ApiResponse<StyleReview> review(@PathVariable long projectId, @RequestBody StyleComparison request) {
        var project = projects.requireOwnedProject(projectId, SecurityUtils.requireCurrentUserId());
        return ApiResponse.success(inspection.compare(project, request));
    }
}
