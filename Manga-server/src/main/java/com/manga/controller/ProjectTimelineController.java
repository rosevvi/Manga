package com.manga.controller;

import com.manga.common.api.ApiResponse;
import com.manga.common.security.SecurityUtils;
import com.manga.dto.BoardOutput;
import com.manga.dto.ProjectTimelinePage;
import com.manga.entity.ProjectModelThought;
import com.manga.service.ProjectTimelineQuery;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequiredArgsConstructor
public class ProjectTimelineController {
    private final ProjectTimelineQuery timeline;

    @GetMapping("/api/v1/projects/{projectId}/assistant/timeline/{turnId}/outputs")
    public ApiResponse<List<BoardOutput>> outputs(@PathVariable long projectId, @PathVariable long turnId) {
        return ApiResponse.success(timeline.outputs(projectId, SecurityUtils.requireCurrentUserId(), turnId));
    }

    @GetMapping("/api/v1/projects/{projectId}/assistant/timeline/{turnId}/thoughts")
    public ApiResponse<List<ProjectModelThought>> thoughts(@PathVariable long projectId, @PathVariable long turnId) {
        return ApiResponse.success(timeline.thoughts(projectId, SecurityUtils.requireCurrentUserId(), turnId));
    }

    @GetMapping("/api/v1/projects/{projectId}/assistant/timeline")
    public ApiResponse<ProjectTimelinePage> timeline(@PathVariable long projectId,
                                                     @RequestParam(required = false) Long beforeId) {
        return ApiResponse.success(timeline.read(projectId, SecurityUtils.requireCurrentUserId(), beforeId));
    }
}
