package com.manga.agent.prompt;

import com.manga.agent.api.CreativeRuntimeResponseCode;
import com.manga.agent.application.RunAdmissionService;
import com.manga.agent.application.StartCreativeRunCommand;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.execution.AgentStepResult;
import com.manga.agent.prompt.PromptDraftRequest.ImageDraft;
import com.manga.agent.prompt.PromptDraftRequest.ShotDraft;
import com.manga.agent.prompt.PromptDraftRuntime.*;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectAssetContracts;
import com.manga.entity.AssetVisual;
import com.manga.entity.AssetVisualReference;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.entity.ProjectScriptChapter;
import com.manga.entity.StoryboardShot;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.ProjectAssetRepository;
import com.manga.repository.StoryboardShotRepository;
import com.manga.service.ProjectRevisionService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.manga.agent.domain.CreativeOperationType.GENERATE_PROMPT_DRAFT;
import static com.manga.agent.prompt.PromptDraftRequest.DEFAULT_VIDEO_ASPECT_RATIO;
import static com.manga.agent.prompt.PromptDraftRequest.DEFAULT_VIDEO_SECONDS;

/** 收集项目内的当前创作素材；生成结果只存入既有的 Creative Run。 */
@Service
@RequiredArgsConstructor
public class PromptDraftService {
    private static final int CHAPTER_EXCERPT_CHARS = 1_800;
    private static final int CHAPTER_EXCERPT_BEFORE_MATCH = 300;
    private static final int MAX_SHOT_ASSETS = 6;
    private final ProjectRevisionService revisions;
    private final ProjectAssetRepository assets;
    private final StoryboardShotRepository shots;
    private final CreativeRunRepository runs;
    private final CreativeStepRepository steps;
    private final ChangeSetCodec codec;
    // Blueprint 编译要读取工具注册，因此在开始任务时才解析受理服务。
    private final ObjectProvider<RunAdmissionService> admission;

    /** 在同一项目版本门内冻结表单、所选参考图和章节资料。 */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result start(long projectId, long userId, PromptDraftRequest request) {
        if (!request.isTargetValid()) throw invalidTarget();
        MangaProject project = revisions.lock(projectId, userId);
        String fingerprint = UUID.nameUUIDFromBytes(codec.write(request).getBytes(StandardCharsets.UTF_8)).toString();
        var existing = runs.findByRequestId(userId, request.requestId());
        if (existing.isPresent()) return replay(existing.orElseThrow(), projectId, fingerprint);

        var projectContext = new ProjectContext(project.getName(), project.getGenre(), project.getArtStyle(),
                project.getArtStyleDescription(), project.getArtStyleImagePrompt());
        Context context = request.field().isImage()
                ? imageContext(projectId, request, projectContext)
                : shotContext(projectId, request, projectContext);
        var started = admission.getObject().admit(StartCreativeRunCommand.manual(userId, request.requestId(),
                projectId, GENERATE_PROMPT_DRAFT, new CreativeResourceReference(CreativeResourceType.PROJECT, projectId),
                AgentPermissionPolicy.READ_ONLY, codec.write(new Snapshot(fingerprint, context))));
        return new Result(started.runId(), started.status(), null, started.errorMessage());
    }

    /** 限定当前项目和发起者，只返回任务状态与已校验的草稿。 */
    @Transactional(readOnly = true)
    public Result find(long projectId, long userId, String runId) {
        var run = runs.findOwned(runId, userId).filter(candidate -> matches(candidate, projectId))
                .orElseThrow(() -> new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.NOT_FOUND));
        return result(run);
    }

    private Result replay(CreativeRun run, long projectId, String fingerprint) {
        boolean sameRequest = matches(run, projectId) && root(run)
                .map(step -> codec.read(step.getInputJson(), CreativeStepInput.class))
                .map(input -> codec.read(input.instruction(), Snapshot.class).requestFingerprint())
                .filter(fingerprint::equals).isPresent();
        if (!sameRequest) {
            throw new BusinessException(CreativeRuntimeResponseCode.IDEMPOTENCY_KEY_CONFLICT, HttpStatus.CONFLICT);
        }
        return result(run);
    }

    private static boolean matches(CreativeRun run, long projectId) {
        return Objects.equals(run.getProjectId(), projectId) && run.getOperationType() == GENERATE_PROMPT_DRAFT;
    }

    private Result result(CreativeRun run) {
        String value = run.getStatus() == CreativeRunStatus.COMPLETED
                ? root(run).map(CreativeStep::getOutputJson).map(output -> codec.read(output, AgentStepResult.class).content()).orElse(null)
                : null;
        return new Result(run.getRunId(), run.getStatus(), value, run.getErrorMessage());
    }

    private Optional<CreativeStep> root(CreativeRun run) {
        return steps.findByRunId(run.getRunId()).stream().filter(step -> step.getParentStepId() == null).findFirst();
    }

    private Context imageContext(long projectId, PromptDraftRequest request, ProjectContext projectContext) {
        var asset = assets.findAsset(projectId, request.assetId()).orElseThrow(PromptDraftService::invalidTarget);
        AssetVisual stored = request.visualId() == null ? null : assets.findVisual(request.visualId())
                .filter(visual -> Objects.equals(visual.getProjectAssetId(), asset.getId()))
                .orElseThrow(PromptDraftService::invalidTarget);
        ImageDraft image = request.image() == null ? savedImage(Objects.requireNonNull(stored)) : request.image();
        if (image.visualKind().getAssetKind() != asset.getAssetKind()) throw invalidTarget();
        var assetContext = new AssetContext(asset.getAssetKind(), new ProjectAssetContracts.Fields(asset.getDisplayName(),
                asset.getOverview(), asset.getRoleLabel(), asset.getIdentityDescription(), asset.getAgeGroup(),
                asset.getAppearanceDescription(), asset.getCostumeDescription(), asset.getLocationDescription(),
                asset.getEnvironmentDescription(), asset.getLightingDescription(), asset.getMaterialDescription()));
        var chapter = chapter(projectId, request.chapterId());
        return new Context(request.field(), projectContext, chapterContext(chapter, asset.getDisplayName()), assetContext,
                references(asset, request.visualId(), image.referenceVisualIds()), image, null, List.of());
    }

    private ImageDraft savedImage(AssetVisual visual) {
        var referenceIds = assets.findReferences(List.of(visual.getId())).stream()
                .map(AssetVisualReference::getReferenceVisualId).toList();
        return new ImageDraft(visual.getVisualKind(), visual.getPrompt(), visual.getNegativePrompt(),
                referenceIds, visual.getImageWidth(), visual.getImageHeight());
    }

    private List<ReferenceContext> references(ProjectAsset asset, Long visualId, List<Long> selected) {
        if (selected == null || selected.isEmpty()) return List.of();
        var ids = selected.stream().distinct().toList();
        var byId = assets.findVisualIds(ids).stream()
                .filter(visual -> Objects.equals(visual.getProjectAssetId(), asset.getId()))
                .collect(Collectors.toMap(AssetVisual::getId, Function.identity()));
        if (byId.size() != ids.size() || ids.stream().anyMatch(id -> id.equals(visualId))) throw invalidTarget();
        return ids.stream().map(byId::get)
                .map(visual -> new ReferenceContext(visual.getVisualKind(), visual.getDisplayName(), visual.getPrompt(),
                        visual.getNegativePrompt())).toList();
    }

    private Context shotContext(long projectId, PromptDraftRequest request, ProjectContext projectContext) {
        StoryboardShot saved = request.shotId() == null ? null : shots.findByProjectAndId(projectId, request.shotId())
                .orElseThrow(PromptDraftService::invalidTarget);
        Long chapterId = request.chapterId();
        if (chapterId == null && request.shot() == null && saved != null) chapterId = saved.getChapterId();
        ShotDraft working = request.shot() == null ? savedShot(Objects.requireNonNull(saved)) : request.shot();
        var shot = new ShotDraft(working.title(), working.sceneName(), working.shotType(), working.cameraMovement(),
                working.durationSeconds(), working.content(), working.dialogue(), working.soundEffect(), working.videoPrompt(),
                Objects.requireNonNullElse(working.seconds(), DEFAULT_VIDEO_SECONDS),
                Objects.requireNonNullElse(working.aspectRatio(), DEFAULT_VIDEO_ASPECT_RATIO));
        var chapter = chapter(projectId, chapterId);
        String cue = StringUtils.hasText(shot.sceneName()) ? shot.sceneName() : shot.title();
        return new Context(request.field(), projectContext, chapterContext(chapter, cue), null, List.of(), null, shot,
                relevantAssets(projectId, chapterId, shot));
    }

    private static ShotDraft savedShot(StoryboardShot shot) {
        return new ShotDraft(shot.getTitle(), shot.getSceneName(), shot.getShotType(), shot.getCameraMovement(),
                shot.getDurationSeconds(), shot.getContent(), shot.getDialogue(), shot.getSoundEffect(), shot.getVideoPrompt(),
                DEFAULT_VIDEO_SECONDS, DEFAULT_VIDEO_ASPECT_RATIO);
    }

    private List<ShotAssetContext> relevantAssets(long projectId, Long chapterId, ShotDraft shot) {
        if (chapterId == null) return List.of();
        String description = "%s\n%s\n%s\n%s".formatted(shot.title(), shot.sceneName(), shot.content(), shot.dialogue());
        return assets.findChapter(projectId, chapterId).stream()
                .filter(asset -> StringUtils.hasText(asset.getDisplayName()) && description.contains(asset.getDisplayName()))
                .limit(MAX_SHOT_ASSETS)
                .map(asset -> new ShotAssetContext(asset.getAssetKind(), asset.getDisplayName(), asset.getAppearanceDescription(),
                        asset.getEnvironmentDescription(), asset.getMaterialDescription())).toList();
    }

    private ProjectScriptChapter chapter(long projectId, Long chapterId) {
        return chapterId == null ? null : revisions.chapter(projectId, chapterId);
    }

    private static ChapterContext chapterContext(ProjectScriptChapter chapter, String cue) {
        if (chapter == null) return null;
        String source = chapter.getRawContent();
        if (source != null && source.length() > CHAPTER_EXCERPT_CHARS) {
            int match = StringUtils.hasText(cue) ? source.indexOf(cue.strip()) : -1;
            int start = Math.max(0, match - CHAPTER_EXCERPT_BEFORE_MATCH);
            source = source.substring(start, Math.min(start + CHAPTER_EXCERPT_CHARS, source.length()));
        }
        return new ChapterContext(chapter.getTitle(), chapter.getSynopsis(), source);
    }

    private static BusinessException invalidTarget() {
        return new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
    }

    /** value 是候选文本，空字符串表示成功生成无对白或无音效。 */
    public record Result(String runId, CreativeRunStatus status, String value, String errorMessage) {}
}
