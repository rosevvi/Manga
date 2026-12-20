package com.manga.service;

import com.manga.agent.api.ProjectScriptAnalysis;
import com.manga.agent.application.ProjectScriptAnalysisQueryService;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.common.constant.ProjectConstants;
import com.manga.common.security.SecurityUtils;
import com.manga.config.ArtStylePresets;
import com.manga.dto.ArtStylePresetResponse;
import com.manga.dto.ProjectOverviewAssetResponse;
import com.manga.dto.ProjectOverviewAssetsResponse;
import com.manga.dto.ProjectOverviewAttentionResponse;
import com.manga.dto.ProjectOverviewChapterResponse;
import com.manga.dto.ProjectOverviewOutputResponse;
import com.manga.dto.ProjectOverviewPipelineResponse;
import com.manga.dto.ProjectOverviewResponse;
import com.manga.dto.ProjectOverviewRunCounts;
import com.manga.dto.ProjectOverviewRunResponse;
import com.manga.dto.ProjectOverviewStyleResponse;
import com.manga.dto.ProjectResponse;
import com.manga.dto.ProjectScriptChapterSummaryResponse;
import com.manga.dto.ProjectScriptResponse;
import com.manga.dto.StoryboardVideoArtifact;
import com.manga.dto.TaskResponse;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.GenerationJob;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ScriptChapterAssetRef;
import com.manga.entity.StoryboardShot;
import com.manga.repository.CreativeChangeSetRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.GenerationJobRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardShotRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 聚合项目制片进度、全剧资产、待办与最近产物。 */
@Service
@RequiredArgsConstructor
public class ProjectOverviewService {

    private static final int ATTENTION_RUN_LIMIT = 8;
    private static final int ATTENTION_SCRIPT_TASK_LIMIT = 5;
    private static final int RECENT_OUTPUT_LIMIT = 8;
    private static final long FAILED_RUN_LOOKBACK_HOURS = 24L;
    private static final String SHOT_TITLE_FALLBACK = "镜头 #%d";
    private static final String SHOT_VIDEO = "SHOT_VIDEO";
    private static final String SHOT_IMAGE = "SHOT_IMAGE";
    private static final String ASSET_IMAGE = "ASSET_IMAGE";

    private final ProjectService projectService;
    private final ProjectScriptService scriptService;
    private final ProjectAssetRepository assetRepository;
    private final StoryboardShotRepository shotRepository;
    private final GenerationJobRepository generationJobRepository;
    private final CreativeRunRepository creativeRunRepository;
    private final CreativeChangeSetRepository changeSetRepository;
    private final ProjectScriptAnalysisQueryService scriptAnalysisQueryService;
    private final ScriptTaskService scriptTaskService;
    private final MediaStorageService mediaStorageService;

    /** 校验项目访问权限后，按当前用户范围读取任务和产物。 */
    public ProjectOverviewResponse getOverview(long projectId) {
        long userId = SecurityUtils.requireCurrentUserId();
        ProjectResponse project = projectService.findById(projectId);
        ProjectScriptResponse script = scriptService.findProjectSummary(projectId);
        List<ProjectScriptChapterSummaryResponse> chapters = script == null ? List.of() : script.chapters();
        Map<Long, ProjectScriptChapterSummaryResponse> chaptersById = chapters.stream()
                .collect(Collectors.toMap(ProjectScriptChapterSummaryResponse::id, Function.identity()));
        ProjectOverviewAssetData assets = loadAssets(projectId, chapters, chaptersById);
        ProjectOverviewShotData shots = loadShots(projectId, userId, chaptersById.keySet());
        ProjectScriptAnalysis analysis = scriptAnalysisQueryService.find(projectId, userId);

        return ProjectOverviewResponse.builder()
                .project(project)
                .workflowStage(project.workflowStage())
                .artStyle(resolveStyle(project))
                .pipeline(buildPipeline(script, chapters, analysis, assets.summary(), shots))
                .assets(assets.summary())
                .chapters(buildChapterProgress(chapters, assets, shots))
                .attention(buildAttention(projectId, userId))
                .scriptAnalysis(analysis)
                .recentOutputs(buildRecentOutputs(projectId, userId, chaptersById, assets, shots.byId()))
                .build();
    }

    /** 批量加载资产、视觉项和章节引用，并生成资产卡片。 */
    private ProjectOverviewAssetData loadAssets(long projectId, List<ProjectScriptChapterSummaryResponse> chapters,
            Map<Long, ProjectScriptChapterSummaryResponse> chaptersById) {
        List<ProjectAsset> projectAssets = assetRepository.findProject(projectId);
        List<Long> assetIds = projectAssets.stream().map(ProjectAsset::getId).toList();
        List<AssetVisual> allVisuals = assetRepository.findVisuals(assetIds);
        List<Long> visualIds = allVisuals.stream().map(AssetVisual::getId).toList();
        Set<Long> busyVisualIds = Set.copyOf(assetRepository.busyVisualIds(projectId, visualIds));
        List<Long> artifactIds = allVisuals.stream()
                .map(AssetVisual::getCurrentArtifactId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, CreativeArtifact> artifactById = assetRepository.findArtifacts(artifactIds).stream()
                .collect(Collectors.toMap(CreativeArtifact::getId, Function.identity()));
        Map<Long, List<AssetVisual>> visualsByAsset = allVisuals.stream()
                .collect(Collectors.groupingBy(AssetVisual::getProjectAssetId));
        Map<Long, AssetVisual> visualById = allVisuals.stream()
                .collect(Collectors.toMap(AssetVisual::getId, Function.identity()));

        List<ScriptChapterAssetRef> chapterLinks = assetRepository.findChapterLinks(
                chapters.stream().map(ProjectScriptChapterSummaryResponse::id).toList());
        Map<Long, Set<Long>> chaptersByAsset = new HashMap<>();
        Map<Long, Set<Long>> assetsByChapter = new HashMap<>();
        Set<Long> projectAssetIds = Set.copyOf(assetIds);
        for (ScriptChapterAssetRef link : chapterLinks) {
            if (!projectAssetIds.contains(link.getProjectAssetId()) || !chaptersById.containsKey(link.getChapterId())) {
                continue;
            }
            chaptersByAsset.computeIfAbsent(link.getProjectAssetId(), ignored -> new HashSet<>()).add(link.getChapterId());
            assetsByChapter.computeIfAbsent(link.getChapterId(), ignored -> new HashSet<>()).add(link.getProjectAssetId());
        }

        List<ProjectOverviewAssetResponse> assetItems = new ArrayList<>(projectAssets.size());
        int readyCount = 0;
        int characterCount = 0;
        int sceneCount = 0;
        int propCount = 0;

        for (ProjectAsset asset : projectAssets) {
            switch (asset.getAssetKind()) {
                case CHARACTER -> characterCount++;
                case SCENE -> sceneCount++;
                case PROP -> propCount++;
            }
            List<AssetVisual> visuals = visualsByAsset.getOrDefault(asset.getId(), List.of());
            Set<Long> linkedChapters = chaptersByAsset.getOrDefault(asset.getId(), Set.of());
            ProjectScriptChapterSummaryResponse firstChapter = linkedChapters.stream()
                    .map(chaptersById::get)
                    .min(Comparator.comparingInt(ProjectScriptChapterSummaryResponse::chapterNumber))
                    .orElse(null);
            ProjectOverviewAssetResponse item = toAssetResponse(
                    asset, visuals, artifactById, busyVisualIds, linkedChapters.size(), firstChapter);
            assetItems.add(item);
            if (item.previewUrl() != null) {
                readyCount++;
            }
        }

        assetItems.sort(Comparator
                .comparingInt((ProjectOverviewAssetResponse item) -> item.assetKind().ordinal())
                .thenComparing(item -> item.previewUrl() == null)
                .thenComparing(Comparator.comparingInt(ProjectOverviewAssetResponse::chapterCount).reversed())
                .thenComparingLong(ProjectOverviewAssetResponse::id));

        ProjectOverviewAssetsResponse summary = ProjectOverviewAssetsResponse.builder()
                .totalCount(assetItems.size())
                .readyCount(readyCount)
                .characterCount(characterCount)
                .sceneCount(sceneCount)
                .propCount(propCount)
                .items(List.copyOf(assetItems))
                .build();
        Map<Long, ProjectOverviewAssetResponse> itemsById = assetItems.stream()
                .collect(Collectors.toMap(ProjectOverviewAssetResponse::id, Function.identity()));
        return new ProjectOverviewAssetData(summary, itemsById, visualById, assetsByChapter);
    }

    /** 优先使用资产的主视觉，按仓库顺序回退到其他已生成的视觉。 */
    private ProjectOverviewAssetResponse toAssetResponse(ProjectAsset asset, List<AssetVisual> visuals,
            Map<Long, CreativeArtifact> artifacts, Set<Long> busyVisualIds, int chapterCount,
            ProjectScriptChapterSummaryResponse firstChapter) {
        CreativeArtifact primaryArtifact = null;
        CreativeArtifact firstArtifact = null;
        boolean generating = false;
        int generatedVisualCount = 0;
        for (AssetVisual visual : visuals) {
            generating |= busyVisualIds.contains(visual.getId());
            Long artifactId = visual.getCurrentArtifactId();
            CreativeArtifact artifact = artifactId == null ? null : artifacts.get(artifactId);
            if (artifact == null) {
                continue;
            }
            generatedVisualCount++;
            if (firstArtifact == null) {
                firstArtifact = artifact;
            }
            if (Objects.equals(visual.getId(), asset.getPrimaryVisualId())) {
                primaryArtifact = artifact;
            }
        }
        CreativeArtifact preview = primaryArtifact == null ? firstArtifact : primaryArtifact;
        return ProjectOverviewAssetResponse.builder()
                .id(asset.getId())
                .assetKind(asset.getAssetKind())
                .displayName(asset.getDisplayName())
                .roleLabel(blankToNull(asset.getRoleLabel()))
                .overview(blankToNull(asset.getOverview()))
                .identityDescription(blankToNull(asset.getIdentityDescription()))
                .ageGroup(blankToNull(asset.getAgeGroup()))
                .appearanceDescription(blankToNull(asset.getAppearanceDescription()))
                .costumeDescription(blankToNull(asset.getCostumeDescription()))
                .locationDescription(blankToNull(asset.getLocationDescription()))
                .environmentDescription(blankToNull(asset.getEnvironmentDescription()))
                .lightingDescription(blankToNull(asset.getLightingDescription()))
                .materialDescription(blankToNull(asset.getMaterialDescription()))
                .previewUrl(preview == null ? null : mediaStorageService.previewGeneratedMedia(preview.getUrl()))
                .hasPrimaryVisual(primaryArtifact != null)
                .visualCount(visuals.size())
                .generatedVisualCount(generatedVisualCount)
                .generating(generating)
                .chapterCount(chapterCount)
                .firstChapterId(firstChapter == null ? null : firstChapter.id())
                .firstChapterTitle(firstChapter == null ? null : firstChapter.title())
                .build();
    }

    /** 同一批分镜同时汇总项目及章节进度。 */
    private ProjectOverviewShotData loadShots(long projectId, long userId, Set<Long> chapterIds) {
        List<StoryboardShot> shots = shotRepository.findAllByProjectId(projectId, null);
        Set<Long> videoShotIds = generationJobRepository.latestStoryboardVideos(userId, projectId, null).stream()
                .map(StoryboardVideoArtifact::shotId)
                .collect(Collectors.toSet());
        Map<Long, StoryboardShot> shotById = new HashMap<>();
        Map<Long, ProjectOverviewShotProgress> byChapter = new HashMap<>();
        ProjectOverviewShotProgress total = new ProjectOverviewShotProgress();
        int unassignedCount = 0;

        for (StoryboardShot shot : shots) {
            shotById.put(shot.getId(), shot);
            boolean hasVideo = videoShotIds.contains(shot.getId());
            total.add(shot, hasVideo);
            Long chapterId = shot.getChapterId();
            if (chapterId != null && chapterIds.contains(chapterId)) {
                byChapter.computeIfAbsent(chapterId, ignored -> new ProjectOverviewShotProgress()).add(shot, hasVideo);
            } else {
                unassignedCount++;
            }
        }
        return new ProjectOverviewShotData(shotById, byChapter, total, unassignedCount);
    }

    /** 组装项目级制片指标。 */
    private ProjectOverviewPipelineResponse buildPipeline(ProjectScriptResponse script,
            List<ProjectScriptChapterSummaryResponse> chapters, ProjectScriptAnalysis analysis,
            ProjectOverviewAssetsResponse assets, ProjectOverviewShotData shots) {
        long totalWordCount = chapters.stream().mapToLong(chapter -> Math.max(0, chapter.rawContentLength())).sum();
        int sceneCount = chapters.stream().mapToInt(chapter -> Math.max(0, chapter.sceneCount())).sum();
        ProjectOverviewShotProgress total = shots.total();
        return ProjectOverviewPipelineResponse.builder()
                .hasScript(script != null)
                .scriptId(script == null ? null : script.id())
                .scriptTitle(script == null ? null : script.title())
                .scriptSynopsis(script == null ? null : blankToNull(script.synopsis()))
                .scriptParseStatus(script == null ? null : script.parseStatus())
                .chapterCount(chapters.size())
                .totalWordCount(totalWordCount)
                .sceneCount(sceneCount)
                .scriptAnalyzed(analysis != null && analysis.report() != null)
                .totalAssetCount(assets.totalCount())
                .characterCount(assets.characterCount())
                .sceneAssetCount(assets.sceneCount())
                .propCount(assets.propCount())
                .assetReadyCount(assets.readyCount())
                .shotCount(total.getCount())
                .unassignedShotCount(shots.unassignedCount())
                .totalDurationSeconds(total.getDurationSeconds())
                .shotWithImageCount(total.getImageCount())
                .shotReadyCount(total.getReadyCount())
                .shotCompletedCount(total.getCompletedCount())
                .shotWithVideoCount(total.getVideoCount())
                .build();
    }

    /** 按剧本顺序返回每个章节的独立进度。 */
    private List<ProjectOverviewChapterResponse> buildChapterProgress(List<ProjectScriptChapterSummaryResponse> chapters,
            ProjectOverviewAssetData assets, ProjectOverviewShotData shots) {
        ProjectOverviewShotProgress empty = new ProjectOverviewShotProgress();
        return chapters.stream().map(chapter -> {
            Set<Long> assetIds = assets.assetsByChapter().getOrDefault(chapter.id(), Set.of());
            int readyCount = (int) assetIds.stream().map(assets.itemsById()::get)
                    .filter(asset -> asset.previewUrl() != null).count();
            ProjectOverviewShotProgress progress = shots.byChapter().getOrDefault(chapter.id(), empty);
            return ProjectOverviewChapterResponse.builder()
                    .id(chapter.id())
                    .chapterNumber(chapter.chapterNumber())
                    .title(chapter.title())
                    .synopsis(blankToNull(chapter.synopsis()))
                    .parseStatus(chapter.parseStatus())
                    .wordCount(chapter.rawContentLength())
                    .sceneCount(chapter.sceneCount())
                    .assetCount(assetIds.size())
                    .assetReadyCount(readyCount)
                    .shotCount(progress.getCount())
                    .shotWithImageCount(progress.getImageCount())
                    .shotWithVideoCount(progress.getVideoCount())
                    .durationSeconds(progress.getDurationSeconds())
                    .updatedAt(chapter.updatedAt())
                    .build();
        }).toList();
    }

    /** 解析内置画风和项目自定义画风。 */
    private ProjectOverviewStyleResponse resolveStyle(ProjectResponse project) {
        if (!StringUtils.hasText(project.artStyle())) {
            return null;
        }
        boolean custom = ProjectConstants.CUSTOM_ART_STYLE_KEY.equals(project.artStyle());
        ArtStylePresetResponse preset = custom ? null : ArtStylePresets.getByKey(project.artStyle());
        if (preset != null) {
            return ProjectOverviewStyleResponse.builder()
                    .key(preset.key())
                    .name(preset.name())
                    .description(blankToNull(project.artStyleDescription()) != null
                            ? blankToNull(project.artStyleDescription())
                            : preset.description())
                    .imagePrompt(blankToNull(project.artStyleImagePrompt()) != null
                            ? blankToNull(project.artStyleImagePrompt())
                            : preset.imagePrompt())
                    .referenceImageUrl(preset.referenceImagePath())
                    .build();
        }
        return ProjectOverviewStyleResponse.builder()
                .key(project.artStyle())
                .name(custom ? null : project.artStyleName())
                .custom(custom)
                .description(blankToNull(project.artStyleDescription()))
                .imagePrompt(blankToNull(project.artStyleImagePrompt()))
                .referenceImageUrl(project.artStyleImagePreviewUrl())
                .build();
    }

    /** 待办列表有展示上限，徽标与刷新条件使用项目范围内的实际总数。 */
    private ProjectOverviewAttentionResponse buildAttention(long projectId, long userId) {
        List<String> pendingRunIds = changeSetRepository.findPendingRunIds(userId, projectId);
        Set<String> pendingRunSet = Set.copyOf(pendingRunIds);
        LocalDateTime failedSince = LocalDateTime.now().minusHours(FAILED_RUN_LOOKBACK_HOURS);
        List<ProjectOverviewRunResponse> runItems = creativeRunRepository.findProjectAttentionRuns(
                        userId, projectId, failedSince, ATTENTION_RUN_LIMIT).stream()
                .map(run -> ProjectOverviewRunResponse.builder()
                        .runId(run.getRunId())
                        .conversationId(run.getConversationId())
                        .operationType(run.getOperationType())
                        .targetId(run.getTargetId())
                        .status(run.getStatus())
                        .hasPendingApproval(pendingRunSet.contains(run.getRunId()))
                        .errorMessage(blankToNull(run.getErrorMessage()))
                        .createdAt(run.getCreatedAt())
                        .updatedAt(run.getUpdatedAt())
                        .build())
                .toList();
        ProjectOverviewRunCounts counts = creativeRunRepository.countProjectLiveRuns(userId, projectId);
        List<TaskResponse> scriptTasks = scriptTaskService.listProjectAttention(userId, projectId, ATTENTION_SCRIPT_TASK_LIMIT);
        int activeScriptTasks = scriptTaskService.countActiveInProject(userId, projectId);
        return ProjectOverviewAttentionResponse.builder()
                .activeRunCount(counts.activeCount())
                .waitingRunCount(counts.waitingCount())
                .pendingApprovalCount(pendingRunIds.size())
                .activeScriptTaskCount(activeScriptTasks)
                .runs(runItems)
                .scriptTasks(scriptTasks)
                .build();
    }

    /** 用已加载的分镜和资产补全画廊条目的名称及跳转坐标。 */
    private List<ProjectOverviewOutputResponse> buildRecentOutputs(
            long projectId,
            long userId,
            Map<Long, ProjectScriptChapterSummaryResponse> chapterById,
            ProjectOverviewAssetData assets,
            Map<Long, StoryboardShot> shotById
    ) {
        List<GenerationJob> recentJobs = generationJobRepository.findRecentOutputs(userId, projectId, RECENT_OUTPUT_LIMIT);
        List<ProjectOverviewOutputResponse> outputs = new ArrayList<>(recentJobs.size());
        for (GenerationJob job : recentJobs) {
            CreativeArtifact artifact = job.getListingArtifact();
            if (artifact == null || !StringUtils.hasText(artifact.getUrl())) {
                continue;
            }
            boolean video = job.getMediaKind() == ChangeSetKind.VIDEO_GENERATION;
            var output = ProjectOverviewOutputResponse.builder()
                    .jobId(job.getJobId())
                    .runId(job.getRunId())
                    .previewUrl(mediaStorageService.previewGeneratedMedia(artifact.getUrl()))
                    .video(video)
                    .adopted(artifact.getAdoptedAt() != null)
                    .createdAt(job.getFinishedAt() != null ? job.getFinishedAt() : job.getCreatedAt());

            if (job.getShotId() != null) {
                StoryboardShot shot = shotById.get(job.getShotId());
                output.outputKind(video ? SHOT_VIDEO : SHOT_IMAGE)
                        .shotId(job.getShotId());
                if (shot == null) {
                    output.title(SHOT_TITLE_FALLBACK.formatted(job.getShotId()));
                } else {
                    output.title(formatShotTitle(shot))
                            .subtitle(resolveShotSubtitle(shot, chapterById))
                            .chapterId(shot.getChapterId());
                }
            } else {
                Long visualId = job.getTargetVisualId();
                AssetVisual visual = visualId == null ? null : assets.visualsById().get(visualId);
                ProjectOverviewAssetResponse asset = visual == null ? null : assets.itemsById().get(visual.getProjectAssetId());
                output.outputKind(ASSET_IMAGE)
                        .title(asset == null ? "资产图片" : asset.displayName())
                        .subtitle(visual == null ? null : blankToNull(visual.getDisplayName()));
                if (asset != null) {
                    output.chapterId(asset.firstChapterId())
                            .assetId(asset.id())
                            .assetKind(asset.assetKind());
                }
            }
            outputs.add(output.build());
        }
        return List.copyOf(outputs);
    }

    private String formatShotTitle(StoryboardShot shot) {
        String number = blankToNull(shot.getShotNumber());
        String title = blankToNull(shot.getTitle());
        if (number != null && title != null) {
            return number + " · " + title;
        }
        if (title != null) {
            return title;
        }
        return number != null ? number : SHOT_TITLE_FALLBACK.formatted(shot.getId());
    }

    private String resolveShotSubtitle(
            StoryboardShot shot, Map<Long, ProjectScriptChapterSummaryResponse> chapterById) {
        String scene = blankToNull(shot.getSceneName());
        if (scene != null) {
            return scene;
        }
        ProjectScriptChapterSummaryResponse chapter = shot.getChapterId() == null ? null : chapterById.get(shot.getChapterId());
        return chapter == null ? null : chapter.title();
    }

    private static String blankToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
