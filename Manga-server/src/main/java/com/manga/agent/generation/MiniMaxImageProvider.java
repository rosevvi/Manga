package com.manga.agent.generation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.entity.GenerationJob;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.service.MediaStorageService;
import com.manga.service.ProjectAssetService;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/** H3-Image 同步文生图和参考图编辑，显式索取 PNG 数据供平台转存。 */
@Component
public class MiniMaxImageProvider extends SynchronousImageProvider {
    private static final int MAX_REFERENCES = 16;
    private static final int MAX_TOTAL_BYTES = 32 * 1024 * 1024;
    private final ProjectAssetService assets;
    private final MediaStorageService storage;
    private final GenerationProperties properties;

    public MiniMaxImageProvider(ImageGenerationConfigService configs, ExternalHttpClientFactory clients,
            GenerationProperties properties, ChangeSetCodec codec, ObjectMapper mapper,
            ProjectAssetService assets, MediaStorageService storage) {
        super(configs, clients, properties, codec, mapper);
        this.assets = assets;
        this.storage = storage;
        this.properties = properties;
    }

    @Override
    public GenerationProviderKey key() { return GenerationProviderKey.MINIMAX; }

    @Override
    protected Map<String, Object> requestBody(ImageGenerationChange input) {
        ImageGenerationSize.require(key(), input.width(), input.height());
        return Map.of("model", input.model(), "prompt", input.prompt(), "n", 1,
                "size", input.width() + "x" + input.height(),
                "output_format", GenerationConstants.FORMAT, "response_format", "b64_json");
    }

    @Override
    protected ImageRequest prepareRequest(GenerationJob job, ImageGenerationChange input) {
        if (job.getTargetVisualId() == null) return super.prepareRequest(job, input);
        var images = new ArrayList<Map<String, String>>();
        try {
            var references = assets.currentReferenceMedia(job.getProjectId(), job.getTargetVisualId());
            if (references.size() > MAX_REFERENCES) throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE);
            int remaining = Math.min(properties.maxMediaBytes(), MAX_TOTAL_BYTES);
            for (var reference : references) {
                if (remaining <= 0) throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE);
                byte[] bytes = storage.readGeneratedBytes(reference.reference(), remaining);
                remaining -= bytes.length;
                images.add(Map.of("image_url", "data:image/png;base64," + Base64.getEncoder().encodeToString(bytes)));
            }
        } catch (GenerationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE);
        }
        if (images.isEmpty()) return super.prepareRequest(job, input);
        var body = new HashMap<>(requestBody(input));
        body.put("images", images);
        return new ImageRequest(GenerationConstants.IMAGE_EDIT_PATH, MediaType.APPLICATION_JSON, body);
    }
}
