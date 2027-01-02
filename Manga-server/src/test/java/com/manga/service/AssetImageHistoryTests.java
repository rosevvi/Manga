package com.manga.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.generation.GenerationProviderKey;
import com.manga.agent.generation.ImageGenerationChange;
import com.manga.agent.generation.ImageReference;
import com.manga.entity.AssetVisual;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.GenerationJob;
import com.manga.entity.MangaProject;
import com.manga.entity.ProjectAsset;
import com.manga.mapper.StudioMapper;
import com.manga.repository.ProjectAssetRepository;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AssetImageHistoryTests {
    @Test
    void showsTheSubmittedPromptAndPinnedReferenceForEachVersion() {
        var mapper = mock(StudioMapper.class);
        var assets = mock(ProjectAssetRepository.class);
        var storage = mock(MediaStorageService.class);
        var codec = new ChangeSetCodec(new ObjectMapper(), Validation.buildDefaultValidatorFactory().getValidator());
        var projects = mock(ProjectService.class);
        when(projects.requireAccessibleProject(1L, 2L)).thenReturn(MangaProject.builder().ownerUserId(3L).build());
        when(storage.previewUserImage("private-style", 3L)).thenReturn("/preview/style");
        var service = new AssetImageHistoryService(mapper, assets, projects,
                mock(ProjectAssetService.class), storage, mock(MediaUploadService.class), codec);
        var visual = new AssetVisual();
        visual.setProjectAssetId(3L);
        visual.setCurrentArtifactId(10L);
        visual.setPrompt("后续编辑的提示词");
        when(assets.findVisual(4L)).thenReturn(Optional.of(visual));
        when(assets.findAsset(1L, 3L)).thenReturn(Optional.of(new ProjectAsset()));
        var request = new ImageGenerationChange(GenerationProviderKey.APIMART, 5L, "test-model",
                "【主体】原始森林与小湖\n【光影】晨雾", 1536, 1024, null,
                List.of(new ImageReference(8L, 9L, "STYLE_ANCHOR", "private-path"),
                        new ImageReference(null, null, "STYLE_ANCHOR", "private-style")));
        when(mapper.visualJobs(1L, 4L)).thenReturn(List.of(GenerationJob.builder()
                .jobId("image-1").requestJson(codec.write(request)).build()));
        var reference = CreativeArtifact.builder().id(9L).projectId(1L).build();
        when(assets.findArtifacts(List.of(9L))).thenReturn(List.of(reference));
        when(storage.previewAsset(reference)).thenReturn("/preview/9");
        when(mapper.candidates(1L, 4L)).thenReturn(List.of(
                CreativeArtifact.builder().id(10L).build(),
                CreativeArtifact.builder().id(6L).jobId("image-1").build()));

        var versions = service.candidates(1L, 2L, 4L);
        assertThat(versions.getFirst().current()).isTrue();
        assertThat(versions.getFirst().generation()).isNull();
        var generation = versions.getLast().generation();
        assertThat(generation.prompt()).isEqualTo(request.prompt());
        assertThat(generation.model()).isEqualTo("test-model");
        assertThat(generation.width()).isEqualTo(1536);
        assertThat(generation.height()).isEqualTo(1024);
        assertThat(generation.references()).containsExactly(
                new ImageReference(8L, 9L, "STYLE_ANCHOR", "/preview/9"),
                new ImageReference(null, null, "STYLE_ANCHOR", "/preview/style"));
        assertThat(codec.write(generation)).doesNotContain("private-path", "configId");
    }
}
