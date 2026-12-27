package com.manga.agent.changeset;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.dto.ProjectUpdateRequest;
import com.manga.entity.MangaProject;
import com.manga.service.ProjectRevisionService;
import com.manga.service.ProjectScriptService;
import com.manga.service.ProjectService;
import com.manga.service.ProjectWorkflowService;
import lombok.RequiredArgsConstructor;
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
    private final ChangeSetCodec codec;

    /** 在提案事务中检验资源归属和参数并提取安全预览。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public PreparedEdit prepare(long projectId, long userId, JsonNode input) {
        ProjectEdit edit = codec.validate(input, ProjectEdit.class);
        MangaProject project = projects.requireOwnedProject(projectId, userId);
        return switch (edit.action()) {
            case UPDATE_PROJECT_METADATA -> {
                projects.validateSettings(mergeProject(project, edit.metadata()), project.getArtStyle());
                yield new PreparedEdit(edit, metadata(project), null);
            }
            case SET_WORKFLOW_STAGE -> new PreparedEdit(edit, project.getWorkflowStage(), null);
            case DELETE_SCRIPT_CHAPTER -> {
                var chapter = revisions.chapter(projectId, edit.chapterId());
                yield new PreparedEdit(edit, Map.of("title", chapter.getTitle()), chapter.getId());
            }
        };
    }

    /** 项目与章节版本检验通过后在审批事务中应用该项编辑。 */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<Long> apply(long projectId, long userId, String actor, ProjectEdit edit) {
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
            case DELETE_SCRIPT_CHAPTER -> {
                scripts.deleteChapterForUser(projectId, edit.chapterId(), userId, actor);
                yield List.of(edit.chapterId());
            }
        };
    }

    private ProjectUpdateRequest mergeProject(MangaProject current, ProjectEdit.Metadata patch) {
        return new ProjectUpdateRequest(unchanged(patch.name(), current.getName()),
                unchanged(patch.description(), current.getDescription()), current.getCoverUrl(),
                unchanged(patch.genre(), current.getGenre()), unchanged(patch.visualTheme(), current.getVisualTheme()),
                unchanged(patch.aspectRatio(), current.getAspectRatio()),
                unchanged(patch.visibilityScope(), current.getVisibilityScope()), unchanged(patch.status(), current.getStatus()),
                unchanged(patch.artStyle(), current.getArtStyle()), unchanged(patch.artStyleDescription(), current.getArtStyleDescription()),
                unchanged(patch.artStyleImagePrompt(), current.getArtStyleImagePrompt()), current.getArtStyleImageUrl());
    }

    private ProjectEdit.Metadata metadata(MangaProject project) {
        return new ProjectEdit.Metadata(project.getName(), project.getDescription(), project.getGenre(), project.getVisualTheme(), project.getAspectRatio(),
                project.getVisibilityScope(), project.getStatus(), project.getArtStyle(), project.getArtStyleDescription(),
                project.getArtStyleImagePrompt());
    }

    private <T> T unchanged(T replacement, T current) {
        return replacement == null ? current : replacement;
    }

    /** 提案写入所需的已校验变更、公开预览和章节版本范围。 */
    public record PreparedEdit(ProjectEdit proposed, Object before, Long chapterId) { }
}
