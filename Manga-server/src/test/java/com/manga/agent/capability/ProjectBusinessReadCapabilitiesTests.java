package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.generation.GenerationError;
import com.manga.agent.generation.GenerationJobQueryService;
import com.manga.agent.generation.GenerationJobStatus;
import com.manga.agent.generation.GenerationJobView;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.common.enums.AssetVisualKind;
import com.manga.common.enums.ProjectAssetKind;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ProjectAssetContracts.Asset;
import com.manga.dto.ProjectAssetContracts.Fields;
import com.manga.dto.ProjectAssetContracts.Visual;
import com.manga.entity.MangaProject;
import com.manga.repository.ProjectRepository;
import com.manga.service.ProjectAssetService;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 验证项目身份固定在可信上下文中，工具输出仅包含可在项目工具中复用的标识。 */
class ProjectBusinessReadCapabilitiesTests {
    private static final long USER_ID = 7;
    private static final long PROJECT_ID = 42;
    private static final long OTHER_PROJECT_ID = 9;
    private static final long CHAPTER_ID = 5;
    private static final long ARTIFACT_ID = 63;
    private static final String JOB_ID = "image-job";
    private static final String PREVIEW_URL = "https://assets.example.test/temporary?signature=sample";

    private final ObjectMapper mapper = new ObjectMapper();
    private final AgentRuntimeContext context = new AgentRuntimeContext(USER_ID, PROJECT_ID, "conversation", "run",
            "step", "session", "owner", 1, Instant.now().plusSeconds(60), AgentPermissionPolicy.READ_ONLY);

    @Test
    void chapterAssetsKeepVisualIdentifiersButOmitSignedPreview() {
        ProjectAssetService assets = mock(ProjectAssetService.class);
        when(assets.chapter(PROJECT_ID, CHAPTER_ID, USER_ID)).thenReturn(List.of(new Asset(11, ProjectAssetKind.CHARACTER,
                new Fields("青岚", null, null, null, null, null, null, null, null, null, null), 12L,
                List.of(new Visual(12, AssetVisualKind.FRONT, "正面设定", "古装人物", null,
                        1024, 1024, GenerationProviderKey.OPENAI, 2L, "gpt-image-2", List.of(), List.of(), ARTIFACT_ID,
                        PREVIEW_URL, null, false, 17L, 19L, null)),
                List.of(), null, null, List.of(), List.of(), List.of())));
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var tool = new ListProjectAssetsCapability(projects(), mapper, assets, new ChangeSetCodec(mapper, factory.getValidator()));
            var payload = tool.execute(new CapabilityCommand(mapper.createObjectNode().put("chapterId", CHAPTER_ID)), context).data();
            assertThat(payload.at("/items/0/visuals/0/currentArtifactId").longValue()).isEqualTo(ARTIFACT_ID);
            assertThat(payload.at("/items/0/visuals/0/viewTemplateId").longValue()).isEqualTo(17L);
            assertThat(payload.at("/items/0/visuals/0/variantId").longValue()).isEqualTo(19L);
            assertThat(payload.toString()).doesNotContain("previewUrl", PREVIEW_URL);
        }
    }

    @Test
    void jobLookupRejectsAnotherProjectEvenWhenUserOwnsIt() {
        GenerationJobQueryService jobs = mock(GenerationJobQueryService.class);
        when(jobs.find(USER_ID, JOB_ID)).thenReturn(job(OTHER_PROJECT_ID));
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var tool = new ListGenerationJobsCapability(projects(), mapper, jobs, new ChangeSetCodec(mapper, factory.getValidator()));
            var input = new CapabilityCommand(mapper.createObjectNode().put("jobId", JOB_ID));
            assertThatThrownBy(() -> tool.execute(input, context)).isInstanceOf(BusinessException.class)
                    .hasMessage(GenerationError.NOT_FOUND.message());

            when(jobs.find(USER_ID, JOB_ID)).thenReturn(job(PROJECT_ID));
            var payload = tool.execute(input, context).data();
            assertThat(payload.at("/items/0/artifactId").longValue()).isEqualTo(ARTIFACT_ID);
            assertThat(payload.toString()).doesNotContain("artifactUrl", PREVIEW_URL, "reconciliationNote");
        }
    }

    private ProjectRepository projects() {
        ProjectRepository projects = mock(ProjectRepository.class);
        MangaProject project = new MangaProject();
        project.setId(PROJECT_ID);
        when(projects.findAccessibleById(PROJECT_ID, USER_ID)).thenReturn(Optional.of(project));
        return projects;
    }

    private GenerationJobView job(long projectId) {
        return new GenerationJobView(80L, JOB_ID, "run", "step", "approval", projectId, GenerationProviderKey.AGNES,
                GenerationJobStatus.SUCCEEDED, 100, false, null, null, ARTIFACT_ID,
                PREVIEW_URL, null, null, null, null, "核对记录");
    }
}
