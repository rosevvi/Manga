package com.manga.agent.generation;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.entity.GenerationJob;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.service.MediaStorageService;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

/** MiniMax 接受原始媒体链接或本地素材的 Data URI。 */
@Component
public class MiniMaxVideoProvider extends H3VideoProvider {
    public MiniMaxVideoProvider(VideoGenerationConfigService videoConfigs, ExternalHttpClientFactory clients,
            GenerationProperties properties, ChangeSetCodec codec, MediaStorageService mediaStorage) {
        super(videoConfigs, clients, properties, codec, mediaStorage);
    }

    @Override
    public GenerationProviderKey key() { return GenerationProviderKey.MINIMAX; }

    @Override
    protected MediaResolver mediaResolver(WebClient gateway, GenerationJob job) {
        int[] remaining = { MAX_LOCAL_MEDIA_TOTAL_BYTES };
        return (ref, audio) -> resolveMediaInput(job, ref, job.getUserId(), audio, remaining);
    }
}
