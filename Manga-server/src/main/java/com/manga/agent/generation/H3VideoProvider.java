package com.manga.agent.generation;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.entity.GenerationJob;
import com.manga.integration.ai.MiniMaxEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.service.MediaStorageService;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** H3 V2 异步协议。提交只记录任务标识，下载链接从任务详情获取。 */
abstract class H3VideoProvider extends AsyncVideoProvider {
    private static final String CREATE_PATH = "/v2/video_generation";
    private static final String QUERY_PATH = "/v2/query/video_generation/{id}";

    protected H3VideoProvider(VideoGenerationConfigService videoConfigs, ExternalHttpClientFactory clients,
            GenerationProperties properties, ChangeSetCodec codec, MediaStorageService mediaStorage) {
        super(videoConfigs, clients, properties, codec, mediaStorage);
    }

    @Override
    protected String rootBaseUrl(String address) {
        return MiniMaxEndpoint.rootBaseUrl(address);
    }

    /** 组装并上传参考素材后提交 H3 视频生成请求，在素材处理间隙及正式提交前实时检查取消状态。 */
    @Override
    public GenerationSubmission submit(GenerationJob job) {
        try {
            checkNotCancelledBeforeSubmit(job);
            var config = resolve(job);
            var input = codec.read(job.getRequestJson(), VideoGenerationChange.class);
            if (!Objects.equals(input.model(), config.defaultModel())) {
                throw new GenerationException(GenerationError.AUTHENTICATION);
            }
            WebClient gateway = client(config);
            var body = requestBody(job, input, mediaResolver(gateway, job));
            checkNotCancelledBeforeSubmit(job);
            JsonNode result = exchange(gateway.post().uri(CREATE_PATH).contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(body), job.getJobId(), true, JsonNode.class);
            String id = result.path("task_id").asText("");
            if (!VIDEO_ID.matcher(id).matches()) {
                throw new GenerationException(GenerationError.SUBMISSION_UNKNOWN,
                        GenerationErrorFormatter.fromProviderPayload("未收到视频任务标识", null, result.path("error")));
            }
            return new GenerationSubmission(id, new GenerationSnapshot(GenerationJobStatus.SUBMITTED, null, null, null));
        } catch (GenerationSubmissionAbortedException aborted) {
            return cancelledBeforeSubmit();
        }
    }

    @FunctionalInterface
    protected interface MediaResolver {
        String resolve(String reference, boolean audio);
    }

    protected abstract MediaResolver mediaResolver(WebClient gateway, GenerationJob job);

    private Map<String, Object> requestBody(GenerationJob job, VideoGenerationChange input, MediaResolver media) {
        var content = new ArrayList<Map<String, Object>>();
        VideoGenerationMode mode = input.resolvedMode();
        String prompt = compileVideoPrompt(job, input.prompt(), mode);
        content.add(Map.of("type", "text", "text", prompt));
        if (mode == VideoGenerationMode.KEYFRAME) {
            addMedia(job, content, "first_frame", input.firstFrameImage(), false, media);
            addMedia(job, content, "last_frame", input.lastFrameImage(), false, media);
        } else if (mode == VideoGenerationMode.REFERENCE) {
            for (String image : Objects.requireNonNullElse(input.referenceImages(), List.<String>of())) {
                addMedia(job, content, "reference_image", image, false, media);
            }
            for (String audio : Objects.requireNonNullElse(input.referenceAudios(), List.<String>of())) {
                addMedia(job, content, "reference_audio", audio, true, media);
            }
        }
        VideoOutputSettings output = input.output();
        Map<String, Object> body = new HashMap<>();
        body.put("model", input.model());
        body.put("content", content);
        body.put("duration", input.seconds());
        body.put("resolution", output == null ? VideoOutputOptions.H3_DEFAULT : output.resolution());
        body.put("ratio", mode == VideoGenerationMode.KEYFRAME ? "adaptive" : input.aspectRatio());
        body.put("generate_audio", output == null || !Boolean.FALSE.equals(output.generateAudio()));
        if (output != null && output.promptExpansionMode() != null) {
            body.put("extra", Map.of("prompt_expansion_mode", output.promptExpansionMode()));
        }
        return body;
    }

    /** 解析单个参考素材并写入 H3 内容数组，上传或读取前实时检查取消状态。 */
    private void addMedia(GenerationJob job, List<Map<String, Object>> content, String role, String ref, boolean audio,
            MediaResolver media) {
        if (ref == null || ref.isBlank()) return;
        checkNotCancelledBeforeSubmit(job);
        String url = media.resolve(ref, audio);
        String type = audio ? "audio_url" : "image_url";
        content.add(Map.of("type", type, "role", role, type, Map.of("url", url)));
    }

    @Override
    public GenerationSnapshot query(GenerationJob job) {
        var config = resolve(job);
        JsonNode task = queryTask(client(config), job);
        return taskSnapshot(job, task, config.baseUrl());
    }

    /** 查询和取消都必须确认上游返回的任务与当前作业一致。 */
    protected JsonNode queryTask(WebClient gateway, GenerationJob job) {
        String id = job.getProviderJobId();
        if (id == null || !VIDEO_ID.matcher(id).matches()) throw new GenerationException(GenerationError.PROTOCOL);
        JsonNode response = exchange(gateway.get().uri(QUERY_PATH, id), job.getJobId(), false, JsonNode.class);
        JsonNode task = response.has("task") ? response.path("task") : response;
        if (!id.equals(task.path("id").asText())) throw new GenerationException(GenerationError.PROTOCOL);
        return task;
    }

    protected GenerationSnapshot taskSnapshot(GenerationJob job, JsonNode task, String baseUrl) {
        return switch (task.path("status").asText()) {
            case "queued", "pending" -> new GenerationSnapshot(job.getStatus() == GenerationJobStatus.RUNNING
                    ? GenerationJobStatus.RUNNING : GenerationJobStatus.SUBMITTED, null, null, null);
            case "running", "processing" -> new GenerationSnapshot(GenerationJobStatus.RUNNING, null, null, null);
            case "succeeded" -> new GenerationSnapshot(GenerationJobStatus.MATERIALIZING, null, null, null,
                    downloadUri(task.path("content").path("url").asText(), baseUrl).toString());
            case "failed", "expired" -> new GenerationSnapshot(GenerationJobStatus.FAILED, null, null,
                    GenerationError.FAILED, null, GenerationErrorFormatter.fromProviderPayload(
                            "视频生成失败", null, task.path("error")));
            case "cancelled", "canceled" -> new GenerationSnapshot(GenerationJobStatus.CANCELLED, null, null, null);
            default -> throw new GenerationException(GenerationError.PROTOCOL);
        };
    }

    @Override
    protected URI downloadUri(String value, String baseUrl) {
        URI uri = resultUri(value);
        if ("https".equalsIgnoreCase(uri.getScheme())) return uri;
        // 使用 HTTP 的私有部署仅允许从配置的同一网关下载，禁止跨站降级。
        URI gateway = URI.create(baseUrl);
        if (!"http".equalsIgnoreCase(gateway.getScheme())
                || !gateway.getRawAuthority().equalsIgnoreCase(uri.getRawAuthority())) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        return uri;
    }
}
