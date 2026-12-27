package com.manga.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.prompt.ProjectArtStyleResolver;
import com.manga.common.api.ApiResponse;
import com.manga.common.security.SecurityUtils;
import com.manga.dto.AssetCandidate;
import com.manga.dto.ScriptPart;
import com.manga.dto.StudioStyle;
import com.manga.mapper.StudioMapper;
import com.manga.service.AssetImageHistoryService;
import com.manga.service.MediaStorageService;
import com.manga.service.ProjectService;
import com.manga.service.ScreenplayService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Objects;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/v1/projects/{projectId}/studio")
public class StudioController {
    private final ProjectService projects;
    private final StudioMapper mapper;
    private final ChangeSetCodec codec;
    private final AssetImageHistoryService images;
    private final ScreenplayService screenplay;
    private final ProjectArtStyleResolver styles;
    private final MediaStorageService storage;

    @PostMapping("/visuals/{visualId}/upload")
    public ApiResponse<Boolean> upload(@PathVariable long projectId, @PathVariable long visualId,
                                       @RequestParam MultipartFile file, HttpServletRequest request) throws IOException, NoSuchAlgorithmException {
        images.upload(projectId, SecurityUtils.requireCurrentUserId(), SecurityUtils.requireCurrentUsername(), visualId, file, request);
        return ApiResponse.success(true);
    }

    @GetMapping("/visuals/{visualId}/candidates")
    public ApiResponse<List<AssetCandidate>> candidates(@PathVariable long projectId, @PathVariable long visualId) {
        return ApiResponse.success(images.candidates(projectId, SecurityUtils.requireCurrentUserId(), visualId));
    }

    @PostMapping("/visuals/{visualId}/adopt/{artifactId}")
    public ApiResponse<Boolean> adopt(@PathVariable long projectId, @PathVariable long visualId, @PathVariable long artifactId) {
        images.adopt(projectId, SecurityUtils.requireCurrentUserId(), SecurityUtils.requireCurrentUsername(), visualId, artifactId);
        return ApiResponse.success(true);
    }

    @GetMapping("/screenplays/{chapterId}")
    public ApiResponse<List<ScriptPart>> screenplay(@PathVariable long projectId, @PathVariable long chapterId) {
        return ApiResponse.success(screenplay.read(projectId, chapterId, SecurityUtils.requireCurrentUserId()));
    }

    @PostMapping("/screenplays/{chapterId}/render")
    public ApiResponse<List<ScriptPart>> render(@PathVariable long projectId, @PathVariable long chapterId) {
        return ApiResponse.success(screenplay.render(projectId, chapterId, SecurityUtils.requireCurrentUserId(),
                SecurityUtils.requireCurrentUsername()));
    }

    @GetMapping("/style")
    public ApiResponse<StudioStyle> style(@PathVariable long projectId) {
        var project = projects.requireAccessibleProject(projectId, SecurityUtils.requireCurrentUserId());
        var style = styles.resolve(project);
        var bible = codec.tree(Objects.requireNonNullElse(project.getWorldVisualBibleJson(), "{}"));
        var url = storage.normalizeStoredMediaReference(project.getArtStyleImageUrl());
        var preview = url == null ? null : storage.previewUserImage(url, project.getOwnerUserId());
        return ApiResponse.success(new StudioStyle(style == null ? null : style.name(), style == null ? null : style.imageStyle(),
                bible.path("renderingMedium").asText(""), bible.path("colorScript").asText(""), url, preview));
    }

    @GetMapping("/drafts/adaptation")
    public ApiResponse<JsonNode> draft(@PathVariable long projectId) {
        projects.requireAccessibleProject(projectId, SecurityUtils.requireCurrentUserId());
        String document = mapper.draft(projectId, "adaptation");
        return ApiResponse.success(codec.tree(document == null ? "{}" : document));
    }

    @PutMapping("/drafts/adaptation")
    public ApiResponse<JsonNode> save(@PathVariable long projectId, @RequestBody JsonNode draft) {
        projects.requireOwnedProject(projectId, SecurityUtils.requireCurrentUserId());
        mapper.saveDraft(projectId, "adaptation", codec.write(draft));
        return ApiResponse.success(draft);
    }
}
