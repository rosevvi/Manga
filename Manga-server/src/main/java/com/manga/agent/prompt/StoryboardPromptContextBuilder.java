package com.manga.agent.prompt;

import com.manga.agent.prompt.PromptDraftRequest.ShotDraft;
import com.manga.entity.AssetVisual;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ProjectScriptChapter;
import com.manga.entity.StoryboardShot;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardShotRepository;
import com.manga.service.ProjectRevisionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 分镜与视频提示词上下文构建器：
 * 负责装配分镜字段、镜头生图、导演演出方案（SHOT_STAGING）与视频提示词（VIDEO_PROMPT）
 * 所需的相邻镜头连续性上下文、章节原文摘录、关联资产视觉锚点与推荐时长。
 */
@Component
@RequiredArgsConstructor
public class StoryboardPromptContextBuilder {

    /** 镜头关联资产摘要的概述与身份裁剪上限。 */
    private static final int SHOT_ASSET_OVERVIEW_MAX_CHARS = 300;
    private static final int SHOT_ASSET_IDENTITY_MAX_CHARS = 240;
    /** 单个资产最多展示的可用设定图清单数量。 */
    private static final int MAX_AVAILABLE_VISUALS_PER_ASSET = 6;

    /** 项目版本与章节查询服务。 */
    private final ProjectRevisionService revisions;
    /** 项目资产与图片项仓储。 */
    private final ProjectAssetRepository assets;
    /** 分镜镜头仓储。 */
    private final StoryboardShotRepository shots;

    /**
     * 构建分镜镜头类字段上下文（含画面、对白、音效、演出方案、镜头生图与视频提示词）。
     *
     * @param projectId 项目主键
     * @param request 草稿请求
     * @param projectContext 已构建的项目级上下文
     * @return 完整的分镜镜头提示词上下文
     */
    public PromptDraftContext buildShotContext(
            long projectId,
            PromptDraftRequest request,
            PromptProjectContext projectContext) {
        StoryboardShot saved = request.shotId() == null ? null : shots.findByProjectAndId(projectId, request.shotId())
                .orElseThrow(PromptContextSupport::invalidTarget);
        Long chapterId = request.chapterId();
        if (chapterId == null && request.shot() == null && saved != null) {
            chapterId = saved.getChapterId();
        }
        ShotDraft working = request.shot() == null ? savedShot(Objects.requireNonNull(saved)) : request.shot();
        String fallbackAspectRatio = StringUtils.hasText(projectContext.aspectRatio())
                ? projectContext.aspectRatio()
                : PromptDraftConstants.DEFAULT_VIDEO_ASPECT_RATIO;
        String notes = working.notes() != null
                ? working.notes()
                : (saved == null ? null : saved.getNotes());
        ShotDraft shot = new ShotDraft(
                working.title(),
                working.sceneName(),
                working.shotType(),
                working.cameraMovement(),
                working.durationSeconds(),
                working.content(),
                working.dialogue(),
                working.soundEffect(),
                working.videoPrompt(),
                Objects.requireNonNullElse(working.seconds(), PromptDraftConstants.DEFAULT_VIDEO_SECONDS),
                Objects.requireNonNullElse(working.aspectRatio(), fallbackAspectRatio),
                notes,
                working.videoMode(),
                working.videoReferences());
        ProjectScriptChapter chapter = chapterId == null ? null : revisions.chapter(projectId, chapterId);
        Long neighborChapterId = chapterId != null ? chapterId : (saved == null ? null : saved.getChapterId());
        PromptShotNeighborContext previousShot = null;
        PromptShotNeighborContext nextShot = null;
        if (saved != null) {
            List<StoryboardShot> chapterShots = shots.findAllByProjectId(projectId, neighborChapterId);
            if (chapterShots != null) {
                for (int i = 0; i < chapterShots.size(); i++) {
                    if (Objects.equals(chapterShots.get(i).getId(), saved.getId())) {
                        if (i > 0) {
                            previousShot = toNeighborContext(chapterShots.get(i - 1));
                        }
                        if (i + 1 < chapterShots.size()) {
                            nextShot = toNeighborContext(chapterShots.get(i + 1));
                        }
                        break;
                    }
                }
            }
        }
        Integer recommendedSeconds = (request.field() == PromptDraftRequest.Field.VIDEO_PROMPT
                || request.field() == PromptDraftRequest.Field.SHOT_STAGING)
                ? VideoDurationAdvisor.recommendSeconds(shot.dialogue(), shot.durationSeconds(), shot.content())
                : null;
        return PromptDraftContext.builder()
                .field(request.field())
                .project(projectContext)
                .chapter(PromptContextSupport.chapterContext(
                        chapter,
                        PromptContextSupport.extractExcerptCue(shot.dialogue()),
                        PromptContextSupport.extractExcerptCue(shot.content()),
                        shot.sceneName(),
                        shot.title()))
                .references(List.of())
                .anchorVisuals(List.of())
                .shot(shot)
                .shotAssets(relevantAssets(projectId, chapterId, shot))
                .previousShot(previousShot)
                .nextShot(nextShot)
                .recommendedSeconds(recommendedSeconds)
                .userInstruction(PromptContextSupport.normalizeOptional(request.userInstruction()))
                .build();
    }

    /** 从已保存分镜镜头还原镜头表单草稿。 */
    private static ShotDraft savedShot(StoryboardShot shot) {
        return new ShotDraft(
                shot.getTitle(),
                shot.getSceneName(),
                shot.getShotType(),
                shot.getCameraMovement(),
                shot.getDurationSeconds(),
                shot.getContent(),
                shot.getDialogue(),
                shot.getSoundEffect(),
                shot.getVideoPrompt(),
                PromptDraftConstants.DEFAULT_VIDEO_SECONDS,
                PromptDraftConstants.DEFAULT_VIDEO_ASPECT_RATIO,
                shot.getNotes(),
                null,
                null);
    }

    /** 将相邻分镜实体转换为轻量连续性摘要，裁剪长文案以控制上下文体积。 */
    private static PromptShotNeighborContext toNeighborContext(StoryboardShot shot) {
        return PromptShotNeighborContext.builder()
                .shotNumber(shot.getShotNumber())
                .title(shot.getTitle())
                .sceneName(shot.getSceneName())
                .shotType(shot.getShotType())
                .cameraMovement(shot.getCameraMovement())
                .durationSeconds(shot.getDurationSeconds())
                .content(PromptContextSupport.truncateOptional(shot.getContent(), PromptDraftConstants.MAX_NEIGHBOR_TEXT_CHARS))
                .dialogue(PromptContextSupport.truncateOptional(shot.getDialogue(), PromptDraftConstants.MAX_NEIGHBOR_TEXT_CHARS))
                .build();
    }

    /** 提取当前镜头涉及的章节资产及其服饰、光照与基准设定图提示词锚点（优先精确命中，其余章节资产顺位补齐上限）。 */
    private List<PromptShotAssetContext> relevantAssets(long projectId, Long chapterId, ShotDraft shot) {
        if (chapterId == null) {
            return List.of();
        }
        List<ProjectAsset> chapterAssets = assets.findChapter(projectId, chapterId);
        if (chapterAssets == null || chapterAssets.isEmpty()) {
            return List.of();
        }
        String referenceLabels = shot.videoReferences() == null
                ? ""
                : shot.videoReferences().stream()
                        .map(PromptDraftRequest.VideoReferenceHint::label)
                        .filter(StringUtils::hasText)
                        .collect(Collectors.joining("\n"));
        String description = "%s\n%s\n%s\n%s\n%s\n%s\n%s".formatted(
                PromptContextSupport.nullToEmpty(shot.title()),
                PromptContextSupport.nullToEmpty(shot.sceneName()),
                PromptContextSupport.nullToEmpty(shot.content()),
                PromptContextSupport.nullToEmpty(shot.dialogue()),
                PromptContextSupport.nullToEmpty(shot.notes()),
                PromptContextSupport.nullToEmpty(shot.videoPrompt()),
                referenceLabels);
        List<ProjectAsset> matched = chapterAssets.stream()
                .filter(asset -> StringUtils.hasText(asset.getDisplayName()) && description.contains(asset.getDisplayName()))
                .toList();
        Set<Long> matchedIds = matched.stream()
                .map(ProjectAsset::getId)
                .collect(Collectors.toSet());
        List<ProjectAsset> selected = Stream.concat(
                        matched.stream(),
                        chapterAssets.stream().filter(asset -> !matchedIds.contains(asset.getId())))
                .limit(PromptDraftConstants.MAX_SHOT_ASSETS)
                .toList();
        if (selected.isEmpty()) {
            return List.of();
        }
        Map<Long, List<AssetVisual>> visualsByAssetId = assets.findVisuals(
                        selected.stream().map(ProjectAsset::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(AssetVisual::getProjectAssetId));
        return selected.stream()
                .map(asset -> {
                    List<AssetVisual> assetVisuals = visualsByAssetId.getOrDefault(asset.getId(), List.of());
                    List<String> availableVisuals = summarizeAvailableVisuals(assetVisuals);
                    return PromptShotAssetContext.builder()
                            .kind(asset.getAssetKind())
                            .name(asset.getDisplayName())
                            .roleLabel(PromptContextSupport.normalizeOptional(asset.getRoleLabel()))
                            .overview(PromptContextSupport.truncateOptional(asset.getOverview(), SHOT_ASSET_OVERVIEW_MAX_CHARS))
                            .identity(PromptContextSupport.truncateOptional(asset.getIdentityDescription(), SHOT_ASSET_IDENTITY_MAX_CHARS))
                            .appearance(asset.getAppearanceDescription())
                            .costume(asset.getCostumeDescription())
                            .environment(asset.getEnvironmentDescription())
                            .lighting(asset.getLightingDescription())
                            .material(asset.getMaterialDescription())
                            .availableVisuals(availableVisuals.isEmpty() ? null : availableVisuals)
                            .primaryVisualPrompt(PromptContextSupport.resolvePrimaryVisualPrompt(asset, assetVisuals))
                            .build();
                })
                .toList();
    }

    /** 汇总单个资产当前已创建的视觉设定图清单（名称、视觉类型与是否已有成图），供演出导演推荐参考图。 */
    private static List<String> summarizeAvailableVisuals(List<AssetVisual> visuals) {
        if (visuals == null || visuals.isEmpty()) {
            return List.of();
        }
        return visuals.stream()
                .sorted(Comparator.comparing(AssetVisual::getId))
                .limit(MAX_AVAILABLE_VISUALS_PER_ASSET)
                .map(visual -> {
                    String title = StringUtils.hasText(visual.getDisplayName())
                            ? visual.getDisplayName().strip()
                            : (visual.getVisualKind() == null ? "视觉图" : visual.getVisualKind().getDisplayName());
                    String kind = visual.getVisualKind() == null ? "" : visual.getVisualKind().getDisplayName();
                    String suffix = visual.getCurrentArtifactId() != null ? "已生图" : "未生图";
                    return StringUtils.hasText(kind) && !title.equals(kind)
                            ? "%s（%s·%s）".formatted(title, kind, suffix)
                            : "%s（%s）".formatted(title, suffix);
                })
                .toList();
    }
}
