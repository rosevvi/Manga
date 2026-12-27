package com.manga.agent.generation;

import com.manga.common.enums.AiProviderType;
import com.manga.entity.GenerationJob;
import com.manga.service.MediaStorageService;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** OpenAI 编辑端点收到清单中已冻结的真实文件。 */
class OpenAiAssetImageProviderTests {
    @Test
    void submitsFrozenReferenceBytesAsMultipart() {
        long projectId = 7;
        long ownerId = 14;
        long targetId = 22;
        long referenceId = 31;
        long currentArtifact = 41;
        int byteLimit = 4096;
        byte[] currentBytes = {1, 5, 9};
        var storage = mock(MediaStorageService.class);
        var properties = mock(GenerationProperties.class);
        var configs = new ImageGenerationConfigService(null, null);
        var provider = new OpenAiImageProvider(configs, null, properties, null, null, storage);

        when(properties.maxMediaBytes()).thenReturn(byteLimit);
        when(storage.readImageInput("/uploads/reference.png", ownerId, byteLimit)).thenReturn(currentBytes);
        var job = GenerationJob.builder().userId(ownerId).projectId(projectId).targetVisualId(targetId).build();
        var endpoint = new GenerationConfigSnapshot(2L, AiProviderType.OPENAI, "https://api.openai.com/v1", null, null, null);
        var input = new ImageGenerationChange(GenerationProviderKey.OPENAI, endpoint.configId(),
                "gateway/image-custom", "绘制三视图", 1024, 1024, endpoint, List.of(
                new ImageReference(referenceId, currentArtifact, "SUBJECT", "/uploads/reference.png")));

        var request = provider.prepareRequest(job, input);

        assertThat(request.path()).isEqualTo(GenerationConstants.IMAGE_EDIT_PATH);
        assertThat(request.contentType()).isEqualTo(MediaType.MULTIPART_FORM_DATA);
        var parts = (MultiValueMap<?, ?>) request.body();
        var images = parts.get("image[]");
        assertThat(images).hasSize(1);
        var file = (ByteArrayResource) ((HttpEntity<?>) images.getFirst()).getBody();
        assertThat(file.getByteArray()).containsExactly(currentBytes);
    }
}
