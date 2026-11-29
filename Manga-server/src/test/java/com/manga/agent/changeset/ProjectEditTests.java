package com.manga.agent.changeset;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.generation.ArtifactApplicationService;
import com.manga.common.enums.ProjectStatus;
import com.manga.common.enums.ProjectVisibilityScope;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectUpdateRequest;
import com.manga.entity.MangaProject;
import com.manga.repository.StoryboardShotRepository;
import com.manga.service.ProjectRevisionService;
import com.manga.service.ProjectScriptService;
import com.manga.service.ProjectService;
import com.manga.service.ProjectWorkflowService;
import com.manga.service.StoryboardShotService;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 防止对话编辑越权、混用编辑动作或意外清空用户没有要求修改的项目字段。 */
class ProjectEditTests {
    @Test
    void validatesProjectScopeAndRequiresExplicitApprovalForDeletionAndVisibility() {
        try (var validator = Validation.buildDefaultValidatorFactory()) {
            ChangeSetCodec codec = new ChangeSetCodec(new ObjectMapper(), validator.getValidator());
            var deletion = codec.validate(codec.tree("""
                    {"action":"DELETE_SCRIPT_CHAPTER","chapterId":21}
                    """), ProjectEdit.class);
            var visibility = codec.validate(codec.tree("""
                    {"action":"UPDATE_PROJECT_METADATA","metadata":{"visibilityScope":"PUBLIC"}}
                    """), ProjectEdit.class);
            assertThat(deletion.requiresExplicitApproval()).isTrue();
            assertThat(visibility.requiresExplicitApproval()).isTrue();
            assertThatThrownBy(() -> codec.validate(codec.tree("""
                    {"action":"DELETE_SCRIPT_CHAPTER","chapterId":21,"projectId":99}
                    """), ProjectEdit.class)).isInstanceOf(BusinessException.class);
            assertThatThrownBy(() -> codec.validate(codec.tree("""
                    {"action":"DELETE_SCRIPT_CHAPTER","chapterId":21,"shotId":2}
                    """), ProjectEdit.class)).isInstanceOf(BusinessException.class);
        }
    }

    @Test
    void preparesAnOwnedSparseEditAndPreservesSavedMediaAndSettingsWhenApproved() {
        try (var validator = Validation.buildDefaultValidatorFactory()) {
            long projectId = 7L;
            long userId = 9L;
            String actor = "user:9";
            var projects = mock(ProjectService.class);
            var scripts = mock(ProjectScriptService.class);
            var artifacts = mock(ArtifactApplicationService.class);
            var codec = new ChangeSetCodec(new ObjectMapper(), validator.getValidator());
            var application = new ProjectEditorApplication(projects, mock(ProjectRevisionService.class),
                    mock(ProjectWorkflowService.class), scripts, mock(StoryboardShotService.class),
                    mock(StoryboardShotRepository.class), artifacts, codec);
            when(projects.requireOwnedProject(projectId, userId)).thenReturn(MangaProject.builder()
                    .name("原项目").description("保留说明").coverUrl("existing-cover")
                    .visibilityScope(ProjectVisibilityScope.PRIVATE).status(ProjectStatus.IN_PROGRESS)
                    .artStyleImageUrl("existing-style").build());
            var edit = application.prepare(projectId, userId, codec.tree("""
                    {"action":"UPDATE_PROJECT_METADATA","metadata":{"name":"新项目名"}}
                    """));
            var request = new ProjectUpdateRequest("新项目名", "保留说明", "existing-cover", null, null,
                    ProjectVisibilityScope.PRIVATE, ProjectStatus.IN_PROGRESS, null, null, null, "existing-style");
            verify(projects).validateSettings(request);
            var ids = application.apply(projectId, userId, actor, 15L, edit.proposed());
            verify(projects).updateForUser(projectId, userId, actor, request);
            assertThat(ids).isEqualTo(List.of(projectId));
            assertThat(edit.proposed().requiresExplicitApproval()).isFalse();
            verifyNoInteractions(scripts, artifacts);
        }
    }
}
