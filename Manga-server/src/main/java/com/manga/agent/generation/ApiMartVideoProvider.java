package com.manga.agent.generation;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.integration.ai.ApiMartEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.service.MediaStorageService;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * APIMart 异步视频协议适配器：
 * - 本地参考图与音频通过官方 {@code /v1/uploads/images}、{@code /v1/uploads/audios} 自动上传换取公网 URL；
 * - 提交至 {@code POST /v1/videos/generations}，通过统一任务接口 {@code GET /v1/tasks/{task_id}?language=zh} 轮询。
 */
@Component
public class ApiMartVideoProvider extends AsyncVideoProvider {

    /** APIMart 官方参考素材上传客户端。 */
    private final ApiMartMediaUploadClient uploadClient;

    /** 注入 APIMart 异步视频提交、轮询、下载及素材上传依赖。 */
    public ApiMartVideoProvider(
            VideoGenerationConfigService videoConfigs,
            ExternalHttpClientFactory clients,
            GenerationProperties properties,
            ChangeSetCodec codec,
            MediaStorageService mediaStorage,
            ApiMartMediaUploadClient uploadClient) {
        super(videoConfigs, clients, properties, codec, mediaStorage);
        this.uploadClient = uploadClient;
    }

    /** 注册 APIMart 视频路由。 */
    @Override
    public GenerationProviderKey key() {
        return GenerationProviderKey.APIMART;
    }

    /** 剥离可选 /v1 路径后缀，统一以 APIMart 根地址发起请求。 */
    @Override
    protected String rootBaseUrl(String address) {
        return ApiMartEndpoint.rootBaseUrl(address);
    }

    /** 解析并上传参考素材后提交异步视频生成任务，上传间隙与正式提交前均实时复核取消状态。 */
    @Override
    public GenerationSubmission submit(GenerationJob job) {
        try {
            checkNotCancelledBeforeSubmit(job);
            ResolvedAiProviderConfig config = resolve(job);
            VideoGenerationChange input = codec.read(job.getRequestJson(), VideoGenerationChange.class);
            if (!input.model().equals(config.defaultModel())) {
                throw new GenerationException(GenerationError.AUTHENTICATION);
            }

            VideoGenerationMode mode = input.resolvedMode();
            WebClient uploader = mode == VideoGenerationMode.TEXT ? null : uploadClient.createUploadClient(config);
            Map<String, String> resolvedCache = new LinkedHashMap<>();

            String firstFrameUrl = null;
            String lastFrameUrl = null;
            List<String> referenceImageUrls = List.of();
            List<String> referenceAudioUrls = List.of();
            if (mode == VideoGenerationMode.KEYFRAME) {
                firstFrameUrl = resolveAndCache(uploader, job, input.firstFrameImage(), false, resolvedCache);
                lastFrameUrl = resolveAndCache(uploader, job, input.lastFrameImage(), false, resolvedCache);
            } else if (mode == VideoGenerationMode.REFERENCE) {
                referenceImageUrls = resolveAndCacheList(uploader, job, input.referenceImages(), false, resolvedCache);
                referenceAudioUrls = resolveAndCacheList(uploader, job, input.referenceAudios(), true, resolvedCache);
            }

            checkNotCancelledBeforeSubmit(job);
            String compiledPrompt = compileVideoPrompt(job, input.prompt(), mode);
            Map<String, Object> body = ApiMartVideoPayloadBuilder.build(
                    input, compiledPrompt, firstFrameUrl, lastFrameUrl, referenceImageUrls, referenceAudioUrls);

            checkNotCancelledBeforeSubmit(job);
            JsonNode response = exchange(
                    client(config).post().uri(ApiMartConstants.VIDEO_CREATE_PATH)
                            .contentType(MediaType.APPLICATION_JSON)
                            .bodyValue(body),
                    job.getJobId(),
                    true,
                    JsonNode.class);
            String taskId = ApiMartTaskParser.extractSubmittedTaskId(response, "视频");
            return new GenerationSubmission(taskId, new GenerationSnapshot(GenerationJobStatus.SUBMITTED, null, null, null));
        } catch (GenerationSubmissionAbortedException aborted) {
            return cancelledBeforeSubmit();
        }
    }

    /** 轮询 APIMart 统一任务状态接口，返回进度或成片下载地址。 */
    @Override
    public GenerationSnapshot query(GenerationJob job) {
        ResolvedAiProviderConfig config = resolve(job);
        if (job.getProviderJobId() == null || !ApiMartConstants.TASK_ID_PATTERN.matcher(job.getProviderJobId()).matches()) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        JsonNode response = exchange(
                client(config).get().uri(builder -> builder.path(ApiMartConstants.TASK_QUERY_PATH)
                        .queryParam(ApiMartConstants.QUERY_LANGUAGE_PARAM, ApiMartConstants.QUERY_LANGUAGE_ZH)
                        .build(job.getProviderJobId())),
                job.getJobId(),
                false,
                JsonNode.class);
        return ApiMartTaskParser.parseTaskSnapshot(response, job.getStatus(), true, "视频");
    }

    /** 对同一视频提交中的重复参考素材去重，每次实际上传前先复核取消状态。 */
    private String resolveAndCache(
            WebClient uploader,
            GenerationJob job,
            String reference,
            boolean audio,
            Map<String, String> cache) {
        if (reference == null || reference.isBlank()) {
            return null;
        }
        checkNotCancelledBeforeSubmit(job);
        String key = (audio ? "audio:" : "image:") + reference.trim();
        return cache.computeIfAbsent(key, ignored -> {
            checkNotCancelledBeforeSubmit(job);
            return uploadClient.resolveVideoReferenceUrl(uploader, job, reference, audio, mediaStorage);
        });
    }

    /** 按原始顺序解析一组参考图片或参考音频引用。 */
    private List<String> resolveAndCacheList(
            WebClient uploader,
            GenerationJob job,
            List<String> references,
            boolean audio,
            Map<String, String> cache) {
        if (references == null || references.isEmpty()) {
            return List.of();
        }
        List<String> urls = new ArrayList<>(references.size());
        for (String reference : references) {
            String resolved = resolveAndCache(uploader, job, reference, audio, cache);
            if (resolved != null) {
                urls.add(resolved);
            }
        }
        return List.copyOf(urls);
    }
}
