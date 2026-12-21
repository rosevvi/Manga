package com.manga.agent.prompt;

import com.manga.common.constant.WorldVisualBibleConstants;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ProjectScript;
import com.manga.entity.ProjectScriptChapter;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.ProjectScriptChapterRepository;
import com.manga.repository.ProjectScriptRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * 项目级《世界美术圣经》上下文构建器：
 * 单表聚合项目已有资产目录（场景优先）与已导入章节的摘要及正文摘录，供总美术指导生成或增量更新圣经与场景拓扑。
 */
@Component
@RequiredArgsConstructor
public class WorldBiblePromptContextBuilder {

    /** 章节摘要裁剪上限。 */
    private static final int CHAPTER_SYNOPSIS_MAX_CHARS = 300;

    /** 项目资产仓储。 */
    private final ProjectAssetRepository assets;
    /** 项目剧本仓储。 */
    private final ProjectScriptRepository scripts;
    /** 剧本章节仓储。 */
    private final ProjectScriptChapterRepository chapters;

    /**
     * 构建项目级《世界美术圣经》生成或增量更新上下文。
     *
     * @param projectId 项目主键
     * @param request 草稿请求
     * @param projectContext 已构建的项目级上下文
     * @param autoApply 是否开启完成后自动落库
     * @return 完整的世界美术圣经生成上下文
     */
    public PromptDraftContext buildWorldVisualBibleContext(
            long projectId,
            PromptDraftRequest request,
            PromptProjectContext projectContext,
            boolean autoApply) {
        List<ProjectAsset> projectAssets = assets.findProject(projectId);
        List<PromptAssetContext> compactAssets = projectAssets == null
                ? List.of()
                : projectAssets.stream()
                        .sorted(Comparator
                                .comparingInt((ProjectAsset candidate) -> candidate.getAssetKind() == ProjectAssetKind.SCENE ? 0 : 1)
                                .thenComparing(ProjectAsset::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                        .limit(WorldVisualBibleConstants.MAX_BIBLE_ASSETS)
                        .map(PromptContextSupport::toCompactSiblingAssetContext)
                        .toList();
        List<PromptWorldBibleChapterContext> worldChapters = loadWorldBibleChapters(projectId, request.chapterId());
        return PromptDraftContext.builder()
                .field(request.field())
                .project(projectContext)
                .autoApply(autoApply ? Boolean.TRUE : null)
                .siblingAssets(compactAssets)
                .worldChapters(worldChapters)
                .references(List.of())
                .anchorVisuals(List.of())
                .shotAssets(List.of())
                .userInstruction(PromptContextSupport.normalizeOptional(request.userInstruction()))
                .build();
    }

    /** 读取项目已导入章节的紧凑摘要与片段摘录（优先包含本次触发章节及前序章节），单表查询无多余连表。 */
    private List<PromptWorldBibleChapterContext> loadWorldBibleChapters(long projectId, Long focusChapterId) {
        if (scripts == null || chapters == null) {
            return List.of();
        }
        ProjectScript script = scripts.findByProjectId(projectId).orElse(null);
        if (script == null) {
            return List.of();
        }
        List<ProjectScriptChapter> summaries = chapters.findSummaries(script.getId());
        if (summaries == null || summaries.isEmpty()) {
            return List.of();
        }
        List<ProjectScriptChapter> ordered = new ArrayList<>(summaries.size());
        if (focusChapterId != null) {
            summaries.stream()
                    .filter(ch -> Objects.equals(ch.getId(), focusChapterId))
                    .findFirst()
                    .ifPresent(ordered::add);
        }
        for (ProjectScriptChapter summary : summaries) {
            if (ordered.size() >= WorldVisualBibleConstants.MAX_BIBLE_CHAPTERS) {
                break;
            }
            boolean alreadyIncluded = ordered.stream().anyMatch(item -> Objects.equals(item.getId(), summary.getId()));
            if (!alreadyIncluded) {
                ordered.add(summary);
            }
        }
        List<PromptWorldBibleChapterContext> result = new ArrayList<>(ordered.size());
        for (ProjectScriptChapter summary : ordered) {
            ProjectScriptChapter full = chapters.findByIdAndScript(summary.getId(), script.getId()).orElse(summary);
            String excerpt = PromptContextSupport.truncateOptional(
                    full.getRawContent(), WorldVisualBibleConstants.MAX_BIBLE_CHAPTER_EXCERPT_CHARS);
            result.add(new PromptWorldBibleChapterContext(
                    full.getSortOrder(),
                    PromptContextSupport.normalizeOptional(full.getTitle()),
                    PromptContextSupport.truncateOptional(full.getSynopsis(), CHAPTER_SYNOPSIS_MAX_CHARS),
                    excerpt));
        }
        return List.copyOf(result);
    }
}
