package com.manga.controller;

import com.manga.common.api.ApiResponse;
import com.manga.dto.ScreenplayEdit;
import com.manga.dto.ScriptEditionView;
import com.manga.dto.ProductionScript;
import java.util.List;
import com.manga.dto.ScriptProductionView;
import com.manga.dto.StoryOverviewEdit;
import com.manga.dto.StoryOverviewView;
import com.manga.service.ScreenplayService;
import com.manga.service.StoryOverviewService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import static com.manga.common.security.SecurityUtils.requireCurrentUserId;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/projects/{projectId}/studio")
public class StoryController {
    private final ScreenplayService screenplay;
    private final StoryOverviewService overview;

    @GetMapping("/story-overview")
    public ApiResponse<StoryOverviewView> overview(@PathVariable long projectId) {
        return ApiResponse.success(overview.read(projectId, requireCurrentUserId()));
    }

    @PutMapping("/story-overview")
    public ApiResponse<StoryOverviewView> update(@PathVariable long projectId, @Valid @RequestBody StoryOverviewEdit edit) {
        return ApiResponse.success(overview.save(projectId, requireCurrentUserId(), edit));
    }

    @GetMapping("/screenplays/{chapterId}")
    public ApiResponse<ScriptProductionView> read(@PathVariable long projectId, @PathVariable long chapterId) {
        return ApiResponse.success(screenplay.read(projectId, chapterId, requireCurrentUserId()));
    }

    @PostMapping("/screenplays/{chapterId}/render")
    public ApiResponse<ScriptProductionView> render(@PathVariable long projectId, @PathVariable long chapterId,
                                                  @Valid @RequestBody ScreenplayEdit edit) {
        return ApiResponse.success(screenplay.render(projectId, chapterId, requireCurrentUserId(), edit));
    }

    @PostMapping("/screenplays/{chapterId}/original")
    public ApiResponse<ScriptProductionView> original(@PathVariable long projectId, @PathVariable long chapterId,
                                                    @Valid @RequestBody ScreenplayEdit edit) {
        return ApiResponse.success(screenplay.original(projectId, chapterId, requireCurrentUserId(), edit));
    }

    @GetMapping("/screenplays/{chapterId}/editions")
    public ApiResponse<List<ScriptEditionView>> history(@PathVariable long projectId, @PathVariable long chapterId) {
        return ApiResponse.success(screenplay.history(projectId, chapterId, requireCurrentUserId()));
    }

    @GetMapping("/screenplays/{chapterId}/editions/{editionId}")
    public ApiResponse<ProductionScript> preview(@PathVariable long projectId, @PathVariable long chapterId,
                                                @PathVariable long editionId) {
        return ApiResponse.success(screenplay.preview(projectId, chapterId, requireCurrentUserId(), editionId));
    }

    @PostMapping("/screenplays/{chapterId}/editions/{editionId}/restore")
    public ApiResponse<ScriptProductionView> restore(@PathVariable long projectId, @PathVariable long chapterId,
                                                    @PathVariable long editionId, @Valid @RequestBody ScreenplayEdit edit) {
        return ApiResponse.success(screenplay.restore(projectId, chapterId, requireCurrentUserId(), editionId, edit));
    }

    @PutMapping("/screenplays/{chapterId}")
    public ApiResponse<ScriptProductionView> save(@PathVariable long projectId, @PathVariable long chapterId,
                                                @Valid @RequestBody ScreenplayEdit edit) {
        return ApiResponse.success(screenplay.save(projectId, chapterId, requireCurrentUserId(), edit));
    }
}
