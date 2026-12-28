package com.manga.controller;

import com.manga.common.api.ApiResponse;
import com.manga.dto.BoardPlanEdit;
import com.manga.dto.BoardView;
import com.manga.dto.DirectionRequest;
import com.manga.dto.DirectorScriptEdit;
import com.manga.service.StoryboardService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import static com.manga.common.security.SecurityUtils.requireCurrentUserId;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/projects/{projectId}/studio/storyboards/{chapterId}")
public class StoryboardController {
    private final StoryboardService boards;

    @GetMapping
    public ApiResponse<BoardView> read(@PathVariable long projectId, @PathVariable long chapterId) {
        return ApiResponse.success(boards.read(projectId, chapterId, requireCurrentUserId()));
    }

    @PostMapping("/plan")
    public ApiResponse<BoardView> plan(@PathVariable long projectId, @PathVariable long chapterId,
                                       @RequestBody BoardPlanEdit edit) {
        return ApiResponse.success(boards.plan(projectId, chapterId, requireCurrentUserId(), edit));
    }

    @PutMapping("/plan")
    public ApiResponse<BoardView> editPlan(@PathVariable long projectId, @PathVariable long chapterId,
                                           @RequestBody BoardPlanEdit edit) {
        return ApiResponse.success(boards.editPlan(projectId, chapterId, requireCurrentUserId(), edit));
    }

    @PostMapping("/direct")
    public ApiResponse<BoardView> direct(@PathVariable long projectId, @PathVariable long chapterId,
                                        @Valid @RequestBody DirectionRequest request) {
        return ApiResponse.success(boards.direct(projectId, chapterId, requireCurrentUserId(), request));
    }

    @PutMapping("/script")
    public ApiResponse<BoardView> editScript(@PathVariable long projectId, @PathVariable long chapterId,
                                             @Valid @RequestBody DirectorScriptEdit edit) {
        return ApiResponse.success(boards.editScript(projectId, chapterId, requireCurrentUserId(), edit));
    }
}
