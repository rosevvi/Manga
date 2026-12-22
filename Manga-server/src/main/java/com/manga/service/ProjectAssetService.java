package com.manga.service;

import com.manga.agent.domain.CreativeActor;
import com.manga.agent.generation.ImageGenerationChange;
import com.manga.agent.prompt.PromptLanguage;
import com.manga.common.enums.AssetReferenceRole;
import com.manga.common.enums.ProjectAssetError;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.AssetVisualReferenceItem;
import com.manga.dto.ProjectAssetContracts.Asset;
import com.manga.dto.ProjectAssetContracts.AssetSummary;
import com.manga.dto.ProjectAssetContracts.CreateAsset;
import com.manga.dto.ProjectAssetContracts.Fields;
import com.manga.dto.ProjectAssetContracts.RecognizedAsset;
import com.manga.dto.ProjectAssetContracts.SaveVisual;
import com.manga.dto.ProjectAssetContracts.ShotAssetImage;
import com.manga.dto.ProjectAssetContracts.Visual;
import com.manga.dto.ProjectReferenceVisualOption;
import com.manga.dto.StoryboardImageSnapshot;
import com.manga.entity.AssetVisual;
import com.manga.entity.AssetVisualReference;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.GenerationMediaObject;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ScriptChapterAssetRef;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.ProjectRepository;
import com.manga.repository.StoryboardShotRepository;
import com.manga.service.storage.GeneratedMediaFormat;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 管理项目与章节内资产档案、资产图片项、基准图与采用关系。
 */
@Service
@RequiredArgsConstructor
public class ProjectAssetService {
    private final ProjectAssetRepository repository;
    private final ProjectService projects;
    private final ProjectRevisionService revisions;
    private final MediaStorageService storage;
    private final StoryboardShotRepository shots;
    private final StoryboardShotService storyboard;
    private final ProjectRepository projectRepository;
    private final AssetVisualReferenceResolver referenceResolver;
    private final AssetVisualGenerationSettingsBuilder generationSettingsBuilder;
    /** 可选语义指纹与依赖标脏服务，仅在资产视觉设定或产物发生实质变化时通知下游。 */
    private StoryboardSemanticFingerprint semanticFingerprint;
    private StoryboardLineageService lineageService;

    @Autowired(required = false)
    void setStoryboardLineage(StoryboardSemanticFingerprint semanticFingerprint, StoryboardLineageService lineageService) {
        this.semanticFingerprint = semanticFingerprint;
        this.lineageService = lineageService;
    }

    /** 查询项目级目录，供不同章节选择同一资产。 */
    @Transactional(readOnly = true)
    public List<AssetSummary> catalog(long projectId, long userId) {
        projects.requireAccessibleProject(projectId, userId);
        return repository.findProject(projectId).stream()
                .map(asset -> new AssetSummary(asset.getId(), asset.getAssetKind(), asset.getDisplayName())).toList();
    }

    /**
     * 查询项目内全部已生成产物的资产视觉项，供前端跨资产参考图选择器分组展示。
     *
     * @param projectId 项目主键
     * @param userId 当前登录用户主键
     * @return 按画风锚点、基准图与资产类别排序的参考图候选清单
     */
    @Transactional(readOnly = true)
    public List<ProjectReferenceVisualOption> referenceVisualOptions(long projectId, long userId) {
        MangaProject project = projects.requireAccessibleProject(projectId, userId);
        Long styleAnchorVisualId = resolveStyleAnchorVisualId(projectId, project);
        return referenceResolver.buildReferenceVisualOptions(projectId, styleAnchorVisualId);
    }

    /** 批量读取章内信息、图片和带角色的参考图，按当前产物生成预览地址。 */
    @Transactional(readOnly = true)
    public List<Asset> chapter(long projectId, long chapterId, long userId) {
        projects.requireAccessibleProject(projectId, userId);
        revisions.chapter(projectId, chapterId);
        List<ProjectAsset> assets = repository.findChapter(projectId, chapterId);
        List<AssetVisual> visuals = repository.findVisuals(assets.stream().map(ProjectAsset::getId).toList());
        List<Long> visualIds = visuals.stream().map(AssetVisual::getId).toList();
        Map<Long, List<AssetVisualReference>> refsByVisual = repository.findReferences(visualIds).stream()
                .collect(Collectors.groupingBy(AssetVisualReference::getVisualId));
        var artifacts = artifactMap(visuals.stream().map(AssetVisual::getCurrentArtifactId).filter(Objects::nonNull).distinct().toList());
        var busy = Set.copyOf(repository.busyVisualIds(projectId, visualIds));
        var groups = visuals.stream().collect(Collectors.groupingBy(AssetVisual::getProjectAssetId,
                Collectors.mapping(visual -> visualView(visual, refsByVisual.getOrDefault(visual.getId(), List.of()),
                        artifacts.get(visual.getCurrentArtifactId()), busy.contains(visual.getId())), Collectors.toList())));
        return assets.stream().map(asset -> new Asset(asset.getId(), asset.getAssetKind(), fields(asset),
                asset.getPrimaryVisualId(), groups.getOrDefault(asset.getId(), List.of()))).toList();
    }

    /** 可在同一事务中新建资产并加入当前章节。 */
    @Transactional
    public long create(long projectId, long userId, CreateAsset request) {
        revisions.lock(projectId, userId);
        if (request.chapterId() != null) revisions.chapter(projectId, request.chapterId());
        ProjectAsset asset = insertAsset(projectId, userId, request.assetKind(), request.fields());
        if (request.chapterId() != null) link(request.chapterId(), asset.getId(), userId);
        return asset.getId();
    }

    /** 章节资产识别回执：区分关联总资产数与首次新建的资产主键（仅新建资产会触发自动概念深化）。 */
    public record RecognitionResult(int totalCount, List<Long> newlyCreatedAssetIds) {}

    /** 与手工编辑共用项目行锁，在多章并发识别时复用同名同类资产，保留人工资料。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public int registerRecognized(long projectId, long chapterId, long userId, List<RecognizedAsset> recognized) {
        return registerRecognizedDetailed(projectId, chapterId, userId, recognized).totalCount();
    }

    /** 与手工编辑共用项目行锁，在多章并发识别时复用同名同类资产，并返回本次首次新建的资产主键清单。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public RecognitionResult registerRecognizedDetailed(long projectId, long chapterId, long userId, List<RecognizedAsset> recognized) {
        revisions.lock(projectId, userId);
        revisions.chapter(projectId, chapterId);
        var byName = new HashMap<String, List<ProjectAsset>>();
        var byId = new HashMap<Long, ProjectAsset>();
        for (var asset : repository.findProject(projectId)) {
            byId.put(asset.getId(), asset);
            byName.computeIfAbsent(assetNameKey(asset.getAssetKind(), asset.getDisplayName()), key -> new ArrayList<>()).add(asset);
        }
        var linked = new HashSet<>(repository.chapterAssetIds(chapterId));
        var additions = new ArrayList<ScriptChapterAssetRef>();
        var recognizedIds = new HashSet<Long>();
        var newlyCreatedIds = new ArrayList<Long>();
        for (RecognizedAsset item : recognized) {
            String key = assetNameKey(item.assetKind(), item.fields().displayName());
            var matches = byName.getOrDefault(key, List.of());
            ProjectAsset asset;
            if (item.existingAssetId() != null) {
                asset = byId.get(item.existingAssetId());
                if (asset == null || asset.getAssetKind() != item.assetKind()) throw new BusinessException(ProjectAssetError.INVALID_MATCH);
            } else if (matches.isEmpty()) {
                asset = insertAsset(projectId, userId, item.assetKind(), item.fields());
                byName.put(key, List.of(asset));
                if (asset.getId() != null) {
                    newlyCreatedIds.add(asset.getId());
                }
            } else if (matches.size() == 1) {
                asset = matches.getFirst();
            } else {
                throw new BusinessException(ProjectAssetError.INVALID_MATCH);
            }
            recognizedIds.add(asset.getId());
            if (linked.add(asset.getId())) additions.add(chapterLink(chapterId, asset.getId(), userId));
        }
        repository.linkAll(additions);
        return new RecognitionResult(recognizedIds.size(), List.copyOf(newlyCreatedIds));
    }

    /** 更新一份项目资产，所有引用它的章节看到相同资料；仅视觉描述实质变化时精准标脏下游，改名不触发返工。 */
    @Transactional
    public void edit(long projectId, long assetId, long userId, Fields fields) {
        revisions.lock(projectId, userId);
        ProjectAsset asset = requireAsset(projectId, assetId);
        ProjectAsset before = snapshotVisualProfile(asset);
        applyFields(asset, fields, userId);
        repository.updateAsset(asset);
        if (semanticFingerprint != null && lineageService != null
                && semanticFingerprint.assetVisualProfileChanged(before, asset)) {
            lineageService.markStaleOnAssetProfileChanged(projectId, assetId,
                    "引用资产《" + asset.getDisplayName() + "》的视觉设定已更新，相关关键帧或视频待复核",
                    CreativeActor.user(userId));
        }
    }

    /** 挂接与移出均为幂等操作，范围由项目和章节共同约束。 */
    @Transactional
    public void setChapterLink(long projectId, long chapterId, long assetId, long userId, boolean present) {
        revisions.lock(projectId, userId);
        revisions.chapter(projectId, chapterId);
        requireAsset(projectId, assetId);
        if (!present) repository.unlink(chapterId, assetId);
        else if (!repository.linked(chapterId, assetId)) link(chapterId, assetId, userId);
    }

    /** 同时保存图片设置和有序跨资产参考关系（含参考角色）；统一先锁项目再锁图片，消除与删除参考图之间的竞态。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public long saveVisual(long projectId, long assetId, Long visualId, long userId, SaveVisual request) {
        MangaProject lockedProject = revisions.lock(projectId, userId);
        ProjectAsset asset = requireAsset(projectId, assetId);
        if (request.visualKind().getAssetKind() != asset.getAssetKind()) throw new BusinessException(ProjectAssetError.INVALID_VISUAL);
        AssetVisual visual = visualId == null ? new AssetVisual() : requireLockedVisual(assetId, visualId);
        List<AssetVisualReferenceItem> requestedRefs = referenceResolver.extractRequestedReferences(request);
        Long styleAnchorVisualId = resolveStyleAnchorVisualId(projectId, lockedProject);
        ValidatedAssetReferences validated = referenceResolver.validateReferences(
                projectId, asset, visual, requestedRefs, styleAnchorVisualId);
        String actor = CreativeActor.user(userId);
        String nextPrompt = value(request.prompt());
        String nextNegativePrompt = value(request.negativePrompt());
        String nextPromptZh = resolveVisualTranslation(request.promptZh(), visual.getPromptZh(), visual.getPrompt(), nextPrompt, visualId != null);
        String nextNegativePromptZh = resolveVisualTranslation(request.negativePromptZh(), visual.getNegativePromptZh(),
                visual.getNegativePrompt(), nextNegativePrompt, visualId != null);
        visual.setProjectAssetId(assetId);
        visual.setVisualKind(request.visualKind());
        visual.setDisplayName(StringUtils.hasText(request.displayName()) ? request.displayName().trim() : request.visualKind().getDisplayName());
        visual.setPrompt(nextPrompt);
        visual.setPromptZh(nextPromptZh);
        visual.setNegativePrompt(nextNegativePrompt);
        visual.setNegativePromptZh(nextNegativePromptZh);
        visual.setImageWidth(request.imageWidth());
        visual.setImageHeight(request.imageHeight());
        visual.setProvider(request.provider());
        visual.setModelConfigId(request.modelConfigId());
        visual.setModelName(value(request.modelName()));
        visual.setUpdatedBy(actor);
        if (visualId == null) {
            visual.setCreatedBy(actor);
            repository.insertVisual(visual);
        } else {
            requireIdle(projectId, visualId);
            repository.updateVisual(visual);
        }
        repository.replaceReferences(visual.getId(), referenceResolver.buildReferenceRows(visual.getId(), validated.items(), actor));
        return visual.getId();
    }

    /** 基准图指向稳定图片项，发布替换后自然使用新产物。 */
    @Transactional
    public void setPrimary(long projectId, long assetId, long visualId, long userId) {
        revisions.lock(projectId, userId);
        ProjectAsset asset = requireAsset(projectId, assetId);
        AssetVisual visual = requireLockedVisual(assetId, visualId);
        if (visual.getCurrentArtifactId() == null) throw new BusinessException(ProjectAssetError.NO_ARTIFACT);
        asset.setPrimaryVisualId(visualId);
        asset.setUpdatedBy(CreativeActor.user(userId));
        repository.updateAsset(asset);
    }

    /**
     * 删除指定资产下的单张图片项：校验项目权限并加项目锁、锁定图片项，联合拦截自身及所有将其作为参考图的未结束生图任务；
     * 若被删图片为当前基准图或项目画风锚点，则同步清空对应指针并清理相关参考图关联。
     *
     * @param projectId 所属项目主键
     * @param assetId 所属资产主键
     * @param visualId 待删除图片项主键
     * @param userId 当前操作用户主键
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteVisual(long projectId, long assetId, long visualId, long userId) {
        revisions.lock(projectId, userId);
        ProjectAsset asset = requireAsset(projectId, assetId);
        requireLockedVisual(assetId, visualId);
        requireIdleForDeletion(projectId, visualId);
        String actor = CreativeActor.user(userId);
        if (Objects.equals(asset.getPrimaryVisualId(), visualId)) {
            repository.clearPrimaryVisual(assetId, visualId, actor);
        }
        if (projectRepository != null) {
            projectRepository.clearStyleAnchorVisualIfMatches(projectId, visualId, actor);
        }
        repository.deleteReferencesInvolving(visualId);
        repository.deleteVisual(visualId);
    }

    /** 读取采用前的分镜缩略图和并发检查所需的项目修订号。 */
    public StoryboardImageSnapshot shotImageContext(long projectId, long shotId, long userId) {
        return storyboard.imageSnapshot(projectId, shotId, userId);
    }

    /** 将章内资产的当前图采用为镜头参考图，镜头记录保存具体产物 ID。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void adoptForShot(long projectId, long shotId, long userId, ShotAssetImage request) {
        revisions.lock(projectId, userId);
        var shot = shots.findByProjectAndId(projectId, shotId).orElseThrow(ProjectAssetService::notFound);
        AssetVisual visual = repository.lockVisual(request.visualId()).orElseThrow(ProjectAssetService::notFound);
        requireAsset(projectId, visual.getProjectAssetId());
        if (shot.getChapterId() == null || !repository.linked(shot.getChapterId(), visual.getProjectAssetId())) {
            throw new BusinessException(ProjectAssetError.NOT_IN_CHAPTER);
        }
        if (!Objects.equals(visual.getCurrentArtifactId(), request.artifactId())) {
            throw new BusinessException(ProjectAssetError.VISUAL_REPLACED, HttpStatus.CONFLICT);
        }
        CreativeArtifact artifact = repository.findArtifacts(List.of(request.artifactId())).stream()
                .filter(item -> item.getProjectId() == projectId && GeneratedMediaFormat.PNG.mimeType().equals(item.getMediaType()))
                .findFirst().orElseThrow(ProjectAssetService::notFound);
        storyboard.adoptGeneratedImage(projectId, shotId, userId, request.expectedProjectRevision(),
                artifact.getId(), artifact.getUrl(), CreativeActor.user(userId));
    }

    /** 隔离同一个图片项的并发受理和草稿编辑，权限与项目修订检查沿用创作入口。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void admitGeneration(long projectId, long visualId, long userId) {
        admitGeneration(projectId, visualId, userId, PromptLanguage.EN);
    }

    /** 隔离同一个图片项的并发受理和草稿编辑，并按指定提示词语言校验生成参数。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void admitGeneration(long projectId, long visualId, long userId, PromptLanguage promptLanguage) {
        revisions.lock(projectId, userId);
        AssetVisual visual = repository.lockVisual(visualId).orElseThrow(ProjectAssetService::notFound);
        requireAsset(projectId, visual.getProjectAssetId());
        requireIdle(projectId, visualId);
        generationSettingsBuilder.build(projectId, visual, userId, promptLanguage);
    }

    /** 使用既有图片参数结构生成提案；资产归属记录在 Run 和 Job 的目标列。 */
    @Transactional(readOnly = true)
    public ImageGenerationChange generationSettings(long projectId, long visualId, long userId) {
        return generationSettings(projectId, visualId, userId, PromptLanguage.EN);
    }

    /** 按调用方选定的提示词语言（英文或中文）构造资产图片生成提案参数。 */
    @Transactional(readOnly = true)
    public ImageGenerationChange generationSettings(long projectId, long visualId, long userId, PromptLanguage promptLanguage) {
        AssetVisual visual = requireVisual(projectId, visualId);
        return generationSettingsBuilder.build(projectId, visual, userId, promptLanguage);
    }

    /** 从手动资产生成指令解析期望提交的提示词语言（默认 EN，显式标记中文时使用 ZH）。 */
    public static PromptLanguage resolveAssetPromptLanguage(String instruction) {
        if (!StringUtils.hasText(instruction)) {
            return PromptLanguage.EN;
        }
        String normalized = instruction.strip();
        if (normalized.contains("中文提示词")
                || normalized.contains("promptLanguage=ZH")
                || "ZH".equalsIgnoreCase(normalized)) {
            return PromptLanguage.ZH;
        }
        return PromptLanguage.EN;
    }

    /** 提交模型前解析已选参考图的最新产物文件（支持同资产及同项目跨资产引用），保留选择顺序。 */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<GenerationMediaObject> currentReferenceMedia(long projectId, long visualId) {
        AssetVisual visual = requireVisual(projectId, visualId);
        ProjectAsset ownerAsset = requireAsset(projectId, visual.getProjectAssetId());
        return referenceResolver.resolveReferenceMedia(projectId, ownerAsset, visual);
    }

    /** 生成成功事务里替换当前指针，并精准标脏依赖该视觉设定图的下游关键帧与候选视频。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void publishCurrent(long projectId, long visualId, long artifactId, String actor) {
        AssetVisual visual = repository.lockVisual(visualId).orElseThrow(ProjectAssetService::notFound);
        ProjectAsset owner = requireAsset(projectId, visual.getProjectAssetId());
        repository.publishVisual(visualId, artifactId, actor);
        if (lineageService != null) {
            lineageService.markStaleOnAssetVisualPublished(projectId, visualId, artifactId,
                    "引用资产图《" + owner.getDisplayName() + " · " + visual.getDisplayName() + "》已更新，相关画面待复核",
                    actor);
        }
    }

    /** 仅提取决定画面表现的视觉属性用于变更比对，刻意忽略名称等展示字段。 */
    private static ProjectAsset snapshotVisualProfile(ProjectAsset source) {
        ProjectAsset copy = new ProjectAsset();
        copy.setAppearanceDescription(source.getAppearanceDescription());
        copy.setCostumeDescription(source.getCostumeDescription());
        copy.setEnvironmentDescription(source.getEnvironmentDescription());
        copy.setLightingDescription(source.getLightingDescription());
        copy.setMaterialDescription(source.getMaterialDescription());
        copy.setPrimaryVisualId(source.getPrimaryVisualId());
        return copy;
    }

    /** 新建并落库单个项目资产实体。 */
    private ProjectAsset insertAsset(long projectId, long userId, ProjectAssetKind kind, Fields fields) {
        ProjectAsset asset = new ProjectAsset();
        asset.setProjectId(projectId);
        asset.setAssetKind(kind);
        asset.setCreatedBy(CreativeActor.user(userId));
        applyFields(asset, fields, userId);
        repository.insertAsset(asset);
        return asset;
    }

    /** 生成跨章节资产去重使用的稳定归一化键（类别 + 归一化名称）。 */
    private static String assetNameKey(ProjectAssetKind kind, String name) {
        return kind.name() + ":" + SceneTopologySupport.normalizeName(name);
    }

    /** 查找并校验属于当前项目的资产图片项。 */
    private AssetVisual requireVisual(long projectId, long visualId) {
        AssetVisual visual = repository.findVisual(visualId).orElseThrow(ProjectAssetService::notFound);
        requireAsset(projectId, visual.getProjectAssetId());
        return visual;
    }

    /** 锁定并校验归属指定资产的图片项。 */
    private AssetVisual requireLockedVisual(long assetId, long visualId) {
        return repository.lockVisual(visualId).filter(visual -> visual.getProjectAssetId() == assetId)
                .orElseThrow(ProjectAssetService::notFound);
    }

    /** 查找并校验归属当前项目的资产实体。 */
    private ProjectAsset requireAsset(long projectId, long assetId) {
        return repository.findAsset(projectId, assetId).orElseThrow(ProjectAssetService::notFound);
    }

    /** 解析项目当前已设置的画风锚点图片项主键。 */
    private Long resolveStyleAnchorVisualId(long projectId, MangaProject project) {
        if (project != null && project.getStyleAnchorVisualId() != null) {
            return project.getStyleAnchorVisualId();
        }
        if (projectRepository == null) {
            return null;
        }
        return projectRepository.findWorldVisualConfigById(projectId)
                .map(MangaProject::getStyleAnchorVisualId)
                .orElse(null);
    }

    /** 校验指定图片项当前没有进行中的生图任务。 */
    private void requireIdle(long projectId, long visualId) {
        if (!repository.busyVisualIds(projectId, List.of(visualId)).isEmpty()) {
            throw new BusinessException(ProjectAssetError.GENERATING, HttpStatus.CONFLICT);
        }
    }

    /** 删除前联合检查图片项自身及所有将其作为参考图的图片项，防止破坏已受理的生图任务。 */
    private void requireIdleForDeletion(long projectId, long visualId) {
        List<Long> referencingVisualIds = repository.findReferencingVisualIds(visualId);
        List<Long> candidates = new ArrayList<>(1 + referencingVisualIds.size());
        candidates.add(visualId);
        candidates.addAll(referencingVisualIds);
        List<Long> busyIds = repository.busyVisualIds(projectId, candidates);
        if (busyIds.isEmpty()) {
            return;
        }
        if (busyIds.contains(visualId)) {
            throw new BusinessException(ProjectAssetError.GENERATING, HttpStatus.CONFLICT);
        }
        throw new BusinessException(ProjectAssetError.REFERENCE_IN_USE, HttpStatus.CONFLICT);
    }

    /** 建立章节与资产的关联记录。 */
    private void link(long chapterId, long assetId, long userId) {
        repository.link(chapterLink(chapterId, assetId, userId));
    }

    /** 构造章节与资产的关联实体。 */
    private ScriptChapterAssetRef chapterLink(long chapterId, long assetId, long userId) {
        var relation = new ScriptChapterAssetRef();
        relation.setChapterId(chapterId);
        relation.setProjectAssetId(assetId);
        relation.setCreatedBy(CreativeActor.user(userId));
        relation.setUpdatedBy(relation.getCreatedBy());
        return relation;
    }

    /** 批量加载产物主键到实体映射。 */
    private Map<Long, CreativeArtifact> artifactMap(List<Long> ids) {
        return repository.findArtifacts(ids).stream().collect(Collectors.toMap(CreativeArtifact::getId, Function.identity()));
    }

    /** 装配单个资产图片项的完整对外视图（同时输出参考图 ID 列表与带角色列表）。 */
    private Visual visualView(AssetVisual visual, List<AssetVisualReference> refs, CreativeArtifact artifact, boolean busy) {
        List<Long> refIds = refs.stream().map(AssetVisualReference::getReferenceVisualId).toList();
        List<AssetVisualReferenceItem> refItems = refs.stream()
                .map(ref -> new AssetVisualReferenceItem(
                        ref.getReferenceVisualId(),
                        ref.getReferenceRole() == null ? AssetReferenceRole.SUBJECT : ref.getReferenceRole()))
                .toList();
        return new Visual(visual.getId(), visual.getVisualKind(), visual.getDisplayName(), visual.getPrompt(), visual.getNegativePrompt(),
                visual.getImageWidth(), visual.getImageHeight(), visual.getProvider(), visual.getModelConfigId(), visual.getModelName(),
                refIds, refItems, visual.getCurrentArtifactId(),
                artifact == null ? null : storage.previewGeneratedMedia(artifact.getUrl()),
                artifact == null ? null : artifact.getCreatedAt(), busy, visual.getPromptZh(), visual.getNegativePromptZh());
    }

    /** 将资产实体映射为包含场景空间拓扑在内的字段视图。 */
    private Fields fields(ProjectAsset asset) {
        return new Fields(asset.getDisplayName(), asset.getOverview(), asset.getRoleLabel(), asset.getIdentityDescription(),
                asset.getAgeGroup(), asset.getAppearanceDescription(), asset.getCostumeDescription(), asset.getLocationDescription(),
                asset.getEnvironmentDescription(), asset.getLightingDescription(), asset.getMaterialDescription(),
                asset.getParentAssetId(), asset.getSpatialRelation());
    }

    /** 按资产类别安全应用表单字段，并委托 {@link SceneTopologySupport} 校验场景母子归属合法性与无环约束。 */
    private void applyFields(ProjectAsset asset, Fields fields, long userId) {
        boolean character = asset.getAssetKind() == ProjectAssetKind.CHARACTER;
        boolean scene = asset.getAssetKind() == ProjectAssetKind.SCENE;
        asset.setDisplayName(fields.displayName().trim());
        asset.setOverview(value(fields.overview()));
        asset.setRoleLabel(character ? value(fields.roleLabel()) : "");
        asset.setIdentityDescription(character ? value(fields.identityDescription()) : "");
        asset.setAgeGroup(character ? value(fields.ageGroup()) : "");
        asset.setAppearanceDescription(character ? value(fields.appearanceDescription()) : "");
        asset.setCostumeDescription(character ? value(fields.costumeDescription()) : "");
        asset.setLocationDescription(scene ? value(fields.locationDescription()) : "");
        asset.setEnvironmentDescription(scene ? value(fields.environmentDescription()) : "");
        asset.setLightingDescription(scene ? value(fields.lightingDescription()) : "");
        asset.setMaterialDescription(asset.getAssetKind() == ProjectAssetKind.PROP ? value(fields.materialDescription()) : "");
        if (scene) {
            List<ProjectAsset> scenes = fields.parentAssetId() == null
                    ? List.of()
                    : repository.findProjectByKind(asset.getProjectId(), ProjectAssetKind.SCENE);
            Long nextParentId = SceneTopologySupport.validateParentScene(
                    asset.getProjectId(), asset.getId(), fields.parentAssetId(), scenes);
            asset.setParentAssetId(nextParentId);
            asset.setSpatialRelation(value(fields.spatialRelation()));
        } else {
            asset.setParentAssetId(null);
            asset.setSpatialRelation("");
        }
        asset.setUpdatedBy(CreativeActor.user(userId));
        asset.setUpdatedAt(LocalDateTime.now());
    }

    /** 规范化可空文本并去首尾空白。 */
    private static String value(String text) {
        return text == null ? "" : text.trim();
    }

    /** 解析应落库的中文译文：显式传入优先，英文变更且未传入新译文时自动清空旧译文防止错配。 */
    private static String resolveVisualTranslation(
            String requestedZh,
            String existingZh,
            String existingEnglish,
            String nextEnglish,
            boolean updating) {
        if (requestedZh != null) {
            return StringUtils.hasText(requestedZh) ? requestedZh.trim() : null;
        }
        if (!StringUtils.hasText(nextEnglish)) {
            return null;
        }
        if (updating && Objects.equals(value(existingEnglish), nextEnglish)) {
            return existingZh;
        }
        return null;
    }

    /** 构造资产未找到异常。 */
    private static BusinessException notFound() {
        return new BusinessException(ProjectAssetError.NOT_FOUND, HttpStatus.NOT_FOUND);
    }
}
