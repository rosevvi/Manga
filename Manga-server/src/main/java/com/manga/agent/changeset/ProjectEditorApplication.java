package com.manga.agent.changeset;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.generation.ArtifactApplicationService;
import com.manga.common.enums.ProjectResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectUpdateRequest;
import com.manga.dto.StoryboardShotOrderRequest;
import com.manga.dto.StoryboardShotUpdateRequest;
import com.manga.entity.MangaProject;
import com.manga.entity.StoryboardShot;
import com.manga.repository.StoryboardShotRepository;
import com.manga.service.ProjectRevisionService;
import com.manga.service.ProjectScriptService;
import com.manga.service.ProjectService;
import com.manga.service.ProjectWorkflowService;
import com.manga.service.StoryboardShotService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/** 项目编辑的提案预览与审批执行复用现有领域写入。 */
@Service
@RequiredArgsConstructor
public class ProjectEditorApplication {
    private final ProjectService projects;
    private final ProjectRevisionService revisions;
    private final ProjectWorkflowService workflow;
    private final ProjectScriptService scripts;
    private final StoryboardShotService storyboards;
    private final StoryboardShotRepository shots;
    private final ArtifactApplicationService artifacts;
    private final ChangeSetCodec codec;

    /** 在提案事务中检验资源归属和参数并提取安全预览。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public PreparedEdit prepare(long projectId, long userId, JsonNode input) {
        ProjectEdit edit = codec.validate(input, ProjectEdit.class);
        MangaProject project = projects.requireOwnedProject(projectId, userId);
        return switch (edit.action()) {
            case UPDATE_PROJECT_METADATA -> {
                projects.validateSettings(mergeProject(project, edit.metadata()));
                yield new PreparedEdit(edit, metadata(project), null);
            }
            case SET_WORKFLOW_STAGE -> new PreparedEdit(edit, project.getWorkflowStage(), null);
            case UPDATE_STORYBOARD_SHOT -> {
                StoryboardShot shot = requireShot(projectId, edit.shotId());
                if (edit.shot().chapterId() != null) {
                    revisions.chapter(projectId, edit.shot().chapterId());
                }
                yield new PreparedEdit(edit, shotPreview(shot), shot.getChapterId());
            }
            case DELETE_STORYBOARD_SHOT -> {
                StoryboardShot shot = requireShot(projectId, edit.shotId());
                yield new PreparedEdit(edit, Map.of("title", shot.getTitle()), shot.getChapterId());
            }
            case REORDER_STORYBOARD_SHOTS -> {
                var order = shots.findAllByProjectId(projectId, null).stream().map(StoryboardShot::getId).toList();
                StoryboardShotService.requireCompleteOrder(order, edit.shotIds());
                yield new PreparedEdit(edit, Map.of("shotIds", order), null);
            }
            case DELETE_SCRIPT_CHAPTER -> {
                var chapter = revisions.chapter(projectId, edit.chapterId());
                yield new PreparedEdit(edit, Map.of("title", chapter.getTitle()), chapter.getId());
            }
            case ADOPT_GENERATED_IMAGE -> {
                var target = artifacts.describeProjectAdoption(edit.jobId(), projectId, userId);
                StoryboardShot shot = requireShot(projectId, target.shotId());
                yield new PreparedEdit(edit, new ImageAdoptionPreview(shot.getId(), shot.getTitle(),
                        shot.getImageArtifactId(), target.artifactId()), shot.getChapterId());
            }
        };
    }

    /** 采用产物时先锁生成作业所属运行，维持统一锁顺序。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockApprovalTarget(ProjectEdit edit, long projectId, long userId) {
        if (edit.action() == ProjectEdit.Action.ADOPT_GENERATED_IMAGE) {
            artifacts.lockProjectAdoption(edit.jobId(), projectId, userId);
        }
    }

    /** 项目与章节版本检验通过后在审批事务中应用该项编辑。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Long> apply(long projectId, long userId, String actor, long expectedRevision, ProjectEdit edit) {
        return switch (edit.action()) {
            case UPDATE_PROJECT_METADATA -> {
                MangaProject project = projects.requireOwnedProject(projectId, userId);
                projects.updateForUser(projectId, userId, actor, mergeProject(project, edit.metadata()));
                yield List.of(projectId);
            }
            case SET_WORKFLOW_STAGE -> {
                workflow.setStage(projectId, userId, edit.workflowStage(), actor);
                yield List.of(projectId);
            }
            case UPDATE_STORYBOARD_SHOT -> {
                StoryboardShot shot = requireShot(projectId, edit.shotId());
                storyboards.updateForUser(projectId, edit.shotId(), userId, actor, mergeShot(shot, edit.shot()));
                yield List.of(edit.shotId());
            }
            case DELETE_STORYBOARD_SHOT -> {
                storyboards.deleteForUser(projectId, edit.shotId(), userId, actor);
                yield List.of(edit.shotId());
            }
            case REORDER_STORYBOARD_SHOTS -> {
                storyboards.reorderForUser(projectId, userId, actor, new StoryboardShotOrderRequest(edit.shotIds()));
                yield List.copyOf(edit.shotIds());
            }
            case DELETE_SCRIPT_CHAPTER -> {
                scripts.deleteChapterForUser(projectId, edit.chapterId(), userId, actor);
                yield List.of(edit.chapterId());
            }
            case ADOPT_GENERATED_IMAGE -> List.of(artifacts.adoptForProject(edit.jobId(), projectId, userId, expectedRevision).shotId());
        };
    }

    private StoryboardShot requireShot(long projectId, long shotId) {
        return shots.findByProjectAndId(projectId, shotId).orElseThrow(() ->
                new BusinessException(ProjectResponseCode.STORYBOARD_SHOT_NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    private ProjectUpdateRequest mergeProject(MangaProject current, ProjectEdit.Metadata patch) {
        return new ProjectUpdateRequest(unchanged(patch.name(), current.getName()),
                unchanged(patch.description(), current.getDescription()), current.getCoverUrl(),
                unchanged(patch.genre(), current.getGenre()), unchanged(patch.aspectRatio(), current.getAspectRatio()),
                unchanged(patch.visibilityScope(), current.getVisibilityScope()), unchanged(patch.status(), current.getStatus()),
                unchanged(patch.artStyle(), current.getArtStyle()), unchanged(patch.artStyleDescription(), current.getArtStyleDescription()),
                unchanged(patch.artStyleImagePrompt(), current.getArtStyleImagePrompt()), current.getArtStyleImageUrl());
    }

    private StoryboardShotUpdateRequest mergeShot(StoryboardShot current, ProjectEdit.Shot patch) {
        Long chapterId = Boolean.TRUE.equals(patch.detachChapter()) ? null : unchanged(patch.chapterId(), current.getChapterId());
        return new StoryboardShotUpdateRequest(chapterId, unchanged(patch.title(), current.getTitle()),
                unchanged(patch.sceneName(), current.getSceneName()), unchanged(patch.shotType(), current.getShotType()),
                unchanged(patch.cameraMovement(), current.getCameraMovement()), unchanged(patch.durationSeconds(), current.getDurationSeconds()),
                unchanged(patch.content(), current.getContent()), unchanged(patch.dialogue(), current.getDialogue()),
                unchanged(patch.soundEffect(), current.getSoundEffect()), current.getImageUrl(),
                unchanged(patch.notes(), current.getNotes()), unchanged(patch.status(), current.getStatus()),
                patch.videoPrompt(), patch.videoPromptZh());
    }

    private ProjectEdit.Metadata metadata(MangaProject project) {
        return new ProjectEdit.Metadata(project.getName(), project.getDescription(), project.getGenre(), project.getAspectRatio(),
                project.getVisibilityScope(), project.getStatus(), project.getArtStyle(), project.getArtStyleDescription(),
                project.getArtStyleImagePrompt());
    }

    private ProjectEdit.Shot shotPreview(StoryboardShot shot) {
        return new ProjectEdit.Shot(shot.getChapterId(), null, shot.getTitle(), shot.getSceneName(), shot.getShotType(),
                shot.getCameraMovement(), shot.getDurationSeconds(), shot.getContent(), shot.getDialogue(), shot.getSoundEffect(),
                shot.getNotes(), shot.getStatus(), shot.getVideoPrompt(), shot.getVideoPromptZh());
    }

    private <T> T unchanged(T replacement, T current) {
        return replacement == null ? current : replacement;
    }

    /** 提案写入所需的已校验变更、公开预览和章节版本范围。 */
    public record PreparedEdit(ProjectEdit proposed, Object before, Long chapterId) { }

    /** 采用图片的公开差异，只展示已转存素材标识。 */
    private record ImageAdoptionPreview(long shotId, String title, Long currentArtifactId, long newArtifactId) { }
}
