package com.manga.service.art;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.manga.agent.prompt.ProjectArtStyleResolver;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.ProjectTurnKind;
import com.manga.common.enums.QcVerdict;
import com.manga.dto.ArtStyleAnalysisRequest;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.dto.StoryStage;
import com.manga.entity.CreativeArtifact;
import com.manga.entity.MangaProject;
import com.manga.repository.ProjectAssetRepository;
import com.manga.service.AiProviderConfigService;
import com.manga.service.MediaStorageService;
import com.manga.service.ProjectModelClient;
import com.manga.service.ProjectTimeline;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static com.manga.common.enums.StoryStatus.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class StyleInspectionTests {
    private final ProjectAssetRepository assets = mock(ProjectAssetRepository.class);
    private final MediaStorageService storage = mock(MediaStorageService.class);
    private final AiProviderConfigService configs = mock(AiProviderConfigService.class);
    private final ProjectModelClient client = mock(ProjectModelClient.class);
    private final ProjectTimeline timeline = mock(ProjectTimeline.class);
    private final StyleInspection inspection = new StyleInspection(assets, storage, mock(ProjectArtStyleResolver.class),
            configs, client, timeline);
    private final MangaProject project = MangaProject.builder().id(7L).ownerUserId(1L).build();

    @Test
    void analyzeUsesSelectedModelAndOneUploadedImageWithoutProjectWrites() {
        var model = mock(ResolvedAiProviderConfig.class);
        when(configs.resolveOwned(1L, 2L, AiModelType.TEXT)).thenReturn(Optional.of(model));
        when(storage.readStyleReference("ref", 1L, StyleInspection.MAX_VLM_IMAGE_BYTES)).thenReturn("data:image/png;base64,encoded");
        var output = new ObjectMapper().createObjectNode().put("prompt", "  透明薄涂，冷暖交界柔和。 ");
        when(client.complete(eq(model), anyList(), anyDouble(), eq(false), isNull())).thenReturn(output);

        assertThat(inspection.analyze(1L, new ArtStyleAnalysisRequest("ref", 2L))).isEqualTo("透明薄涂，冷暖交界柔和。");
        verify(client).complete(eq(model), argThat(messages -> messages.toString().contains("data:image/png;base64,encoded")),
                anyDouble(), eq(false), isNull());
        verifyNoInteractions(assets, timeline);
    }

    @Test
    void analyzeRejectsUnavailableModelAndEmptyOutput() {
        var request = new ArtStyleAnalysisRequest("ref", 2L);
        assertThatThrownBy(() -> inspection.analyze(1L, request)).hasMessageContaining("识图");
        verifyNoInteractions(storage, client);
        when(configs.resolveOwned(1L, 2L, AiModelType.TEXT)).thenReturn(Optional.of(mock(ResolvedAiProviderConfig.class)));
        when(storage.readStyleReference(eq("ref"), eq(1L), anyInt())).thenReturn("data:image/png;base64,encoded");
        when(client.complete(any(), anyList(), anyDouble(), anyBoolean(), any())).thenReturn(new ObjectMapper().createObjectNode());
        assertThatThrownBy(() -> inspection.analyze(1L, request)).hasMessageContaining("未能提炼画风");
    }

    private void prepareComparison() {
        for (long id : List.of(11L, 12L)) {
            var image = CreativeArtifact.builder().id(id).projectId(7L).mediaType("image/png").url("/private/" + id).build();
            when(assets.findArtifacts(List.of(id))).thenReturn(List.of(image));
        }
        when(storage.resolveExternalImageForProvider(anyString(), eq(1L), anyInt())).thenReturn("data:image/png;base64,secret");
        var config = mock(ResolvedAiProviderConfig.class);
        when(config.defaultModel()).thenReturn("识图模型");
        when(configs.resolveDefault(1L)).thenReturn(Optional.of(config));
        when(timeline.submit(7L, 1L, ProjectTurnKind.STYLE_REVIEW, "对比图片 #12 和样板 #11 的画风")).thenReturn(8L);
    }

    @Test
    void comparisonReportsOneTurnWithoutPublishingImagesOrModelText() {
        prepareComparison();
        var output = new ObjectMapper().createObjectNode().put("verdict", "PASS").put("confidence", 0.2)
                .put("suggestion", "data:image/png;base64,secret");
        when(client.complete(any(), anyList(), anyDouble(), anyBoolean(), any())).thenReturn(output);

        inspection.compare(project, new StyleComparison(11, 12));

        var states = ArgumentCaptor.forClass(StoryStage.class);
        var summaries = ArgumentCaptor.forClass(String.class);
        verify(timeline, times(2)).review(eq(8L), states.capture(), summaries.capture());
        assertThat(states.getAllValues()).extracting(StoryStage::status).containsExactly(RUNNING, COMPLETED);
        assertThat(states.getValue().model()).isEqualTo("识图模型");
        assertThat(states.getValue().finishedAt()).isNotNull();
        assertThat(summaries.getValue()).contains("手动判断");
        assertThat(summaries.getAllValues()).allSatisfy(text -> assertThat(text).doesNotContain("secret", "/private/"));
    }

    @Test
    void comparisonFailureLeavesAnActionableMessageWithoutProviderDetails() {
        prepareComparison();
        when(client.complete(any(), anyList(), anyDouble(), anyBoolean(), any())).thenThrow(new IllegalStateException("provider secret"));
        assertThatThrownBy(() -> inspection.compare(project, new StyleComparison(11, 12)))
                .isInstanceOf(IllegalStateException.class);
        var states = ArgumentCaptor.forClass(StoryStage.class);
        verify(timeline, times(2)).review(eq(8L), states.capture(), nullable(String.class));
        assertThat(states.getAllValues()).extracting(StoryStage::status).containsExactly(RUNNING, FAILED);
        assertThat(states.getValue().error()).contains("画风对比失败").doesNotContain("secret");
    }

    @Test
    void styleReviewNeedsEvidenceOnAllFiveDimensions() {
        ObjectNode result = new ObjectMapper().valueToTree(Map.of("verdict", "PASS", "confidence", 0.95,
                "linework", "细线", "coloring", "薄涂", "realism", "概括", "texture", "颗粒", "palette", "灰青"));
        assertThat(inspection.review("model", result).verdict()).isEqualTo(QcVerdict.PASS);

        for (String field : List.of("linework", "coloring", "realism", "texture", "palette")) {
            var missing = result.deepCopy();
            missing.remove(field);
            assertThat(inspection.review("model", missing).verdict()).isEqualTo(QcVerdict.NEEDS_HUMAN_REVIEW);
        }
        result.put("confidence", 0.5);
        assertThat(inspection.review("model", result).verdict()).isEqualTo(QcVerdict.NEEDS_HUMAN_REVIEW);
    }
}
