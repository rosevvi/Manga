package com.manga.service;

import com.manga.common.constant.ProjectConstants;
import com.manga.common.security.SecurityUtils;
import com.manga.dto.ProjectOverviewAssetResponse;
import com.manga.dto.ProjectOverviewAssetsResponse;
import com.manga.dto.ProjectOverviewAttentionResponse;
import com.manga.dto.ProjectOverviewChapterResponse;
import com.manga.dto.ProjectOverviewPipelineResponse;
import com.manga.dto.ProjectOverviewResponse;
import com.manga.dto.ProjectOverviewRunCounts;
import com.manga.dto.ProjectOverviewRunResponse;
import com.manga.dto.ProjectOverviewStyleResponse;
import com.manga.dto.ProjectResponse;
import com.manga.dto.ProjectScriptChapterSummaryResponse;
import com.manga.dto.ProjectScriptResponse;
import com.manga.dto.TaskResponse;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ScriptChapterAssetRef;
import com.manga.mapper.StoryboardMapper;
import com.manga.repository.CreativeChangeSetRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.ProjectAssetRepository;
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
    private static final long FAILED_RUN_LOOKBACK_HOURS = 24L;

    private final ProjectService projectService;
    private final ProjectScriptService scriptService;
    private final ProjectAssetRepository assetRepository;
    private final CreativeRunRepository creativeRunRepository;
    private final CreativeChangeSetRepository changeSetRepository;
    private final ScriptTaskService scriptTaskService;
    private final MediaStorageService mediaStorageService;
    private final ArtStylePresetService presets;
    private final StoryboardMapper boards;

    /** 校验项目访问权限后，按当前用户范围读取任务和产物。 */
    public ProjectOverviewResponse getOverview(long projectId) {
        long userId = SecurityUtils.requireCurrentUserId();
        ProjectResponse project = projectService.findById(projectId);
        ProjectScriptResponse script = scriptService.findProjectSummary(projectId);
        List<ProjectScriptChapterSummaryResponse> chapters = script == null ? List.of() : script.chapters();
        Map<Long, ProjectScriptChapterSummaryResponse> chaptersById = chapters.stream()
                .collect(Collectors.toMap(ProjectScriptChapterSummaryResponse::id, Function.identity()));
        ProjectOverviewAssetData assets = loadAssets(projectId, chapters, chaptersById);

        return ProjectOverviewResponse.builder()
                .project(project)
                .workflowStage(project.workflowStage())
                .artStyle(resolveStyle(project))
                .pipeline(buildPipeline(script, chapters, assets.summary()))
                .boards(boards.progress(projectId))
                .assets(assets.summary())
                .chapters(buildChapterProgress(chapters, assets))
                .attention(buildAttention(projectId, userId))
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
        return new ProjectOverviewAssetData(summary, itemsById, assetsByChapter);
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

    /** 组装项目级制片指标。 */
    private ProjectOverviewPipelineResponse buildPipeline(ProjectScriptResponse script,
            List<ProjectScriptChapterSummaryResponse> chapters,
            ProjectOverviewAssetsResponse assets) {
        long totalWordCount = chapters.stream().mapToLong(chapter -> Math.max(0, chapter.rawContentLength())).sum();
        int sceneCount = chapters.stream().mapToInt(chapter -> Math.max(0, chapter.sceneCount())).sum();
        return ProjectOverviewPipelineResponse.builder()
                .hasScript(script != null)
                .scriptId(script == null ? null : script.id())
                .scriptTitle(script == null ? null : script.title())
                .scriptSynopsis(script == null ? null : blankToNull(script.synopsis()))
                .scriptParseStatus(script == null ? null : script.parseStatus())
                .chapterCount(chapters.size())
                .totalWordCount(totalWordCount)
                .sceneCount(sceneCount)
                .totalAssetCount(assets.totalCount())
                .characterCount(assets.characterCount())
                .sceneAssetCount(assets.sceneCount())
                .propCount(assets.propCount())
                .assetReadyCount(assets.readyCount())
                .build();
    }

    /** 按剧本顺序返回每个章节的独立进度。 */
    private List<ProjectOverviewChapterResponse> buildChapterProgress(List<ProjectScriptChapterSummaryResponse> chapters,
            ProjectOverviewAssetData assets) {
        return chapters.stream().map(chapter -> {
            Set<Long> assetIds = assets.assetsByChapter().getOrDefault(chapter.id(), Set.of());
            int readyCount = (int) assetIds.stream().map(assets.itemsById()::get)
                    .filter(asset -> asset.previewUrl() != null).count();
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
                    .updatedAt(chapter.updatedAt())
                    .build();
        }).toList();
    }

    /** 解析系统媒介和项目自定义画风。 */
    private ProjectOverviewStyleResponse resolveStyle(ProjectResponse project) {
        if (!StringUtils.hasText(project.artStyle())) {
            return null;
        }
        boolean custom = ProjectConstants.CUSTOM_ART_STYLE_KEY.equals(project.artStyle());
        var preset = presets.find(project.artStyle());
        if (preset != null) {
            return ProjectOverviewStyleResponse.builder()
                    .key(preset.getStyleKey())
                    .name(preset.getName())
                    .description(blankToNull(project.artStyleDescription()) != null
                            ? blankToNull(project.artStyleDescription())
                            : preset.getDescription())
                    .imagePrompt(blankToNull(project.artStyleImagePrompt()) != null
                            ? blankToNull(project.artStyleImagePrompt())
                            : preset.getImagePromptZh())
                    .referenceImageUrl(presets.preview(preset))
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

    private static String blankToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
