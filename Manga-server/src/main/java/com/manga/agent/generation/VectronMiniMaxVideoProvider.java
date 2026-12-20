package com.manga.agent.generation;

import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.entity.GenerationJob;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.service.MediaStorageService;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.client.MultipartBodyBuilder;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import org.springframework.web.reactive.function.client.WebClient;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Vectron 将站内素材先上传至 H3 文件服务，生成请求只引用文件 ID。 */
@Component
public class VectronMiniMaxVideoProvider extends H3VideoProvider {
    private static final List<String> FILE_ID_PATHS = List.of("/file/id", "/file/file_id", "/file_id", "/id");
    private static final String CANCEL_PATH = "/v2/video_generation/{id}";
    private static final String UPLOAD_PATH = "/v1/h3/files/upload";
    private static final int MAX_AUDIO_BYTES = 15 * 1024 * 1024;
    private static final int MAX_IMAGE_BYTES = 30 * 1024 * 1024;

    private static final Set<String> AUDIO_FORMATS = Set.of("mp3", "wav");
    private static final Set<String> IMAGE_FORMATS = Set.of("png", "jpg", "jpeg");

    public VectronMiniMaxVideoProvider(VideoGenerationConfigService videoConfigs, ExternalHttpClientFactory clients,
            GenerationProperties properties, ChangeSetCodec codec, MediaStorageService mediaStorage) {
        super(videoConfigs, clients, properties, codec, mediaStorage);
    }

    @Override
    public GenerationProviderKey key() { return GenerationProviderKey.VECTRON_MINIMAX; }

    /** DELETE 也可删除历史记录，先确认任务归属和最新状态。 */
    @Override
    public GenerationSnapshot cancel(GenerationJob job) {
        if (!Boolean.TRUE.equals(job.getCancelRequested())
                || (job.getStatus() != GenerationJobStatus.SUBMITTED && job.getStatus() != GenerationJobStatus.RUNNING)) {
            throw new GenerationException(GenerationError.STATE);
        }
        var config = resolve(job);
        WebClient gateway = client(config);
        JsonNode task = queryTask(gateway, job);
        return switch (task.path("status").asText()) {
            case "queued", "running" -> cancelActive(gateway, job);
            case "succeeded" -> stopped("Vectron 已生成视频，本地已放弃结果");
            default -> taskSnapshot(job, task, config.baseUrl());
        };
    }

    private GenerationSnapshot cancelActive(WebClient gateway, GenerationJob job) {
        String id = job.getProviderJobId();
        try {
            var response = gateway.delete().uri(CANCEL_PATH, id).retrieve().toEntity(JsonNode.class).block(API_TIMEOUT);
            if (response == null) throw new GenerationException(GenerationError.TRANSIENT);
            JsonNode body = response.getBody();
            if (body != null) {
                JsonNode result = body.has("task") ? body.path("task") : body;
                String returnedId = result.path("id").asText(result.path("task_id").asText(id));
                if (!id.equals(returnedId)) throw new GenerationException(GenerationError.PROTOCOL);
                if (cancelled(result)) return stopped("Vectron 已确认取消任务");
            }
        } catch (WebClientResponseException failure) {
            int status = failure.getStatusCode().value();
            if (status == 429 || status >= 500) throw new GenerationException(GenerationError.TRANSIENT);
            return stopped("本地已停止，Vectron 未确认取消（HTTP " + status + "），请核对上游任务状态");
        } catch (GenerationException failure) {
            throw failure;
        } catch (RuntimeException failure) {
            throw new GenerationException(GenerationError.TRANSIENT, GenerationErrorFormatter.fromThrowable(failure));
        }

        // 204 或仅返回受理信息时再查一次。已收到成功响应，不能因后续查询失败而重复 DELETE。
        try {
            JsonNode latest = queryTask(gateway, job);
            if (cancelled(latest)) return stopped("Vectron 已确认取消任务");
            if ("succeeded".equals(latest.path("status").asText())) {
                return stopped("Vectron 已生成视频，本地已放弃结果");
            }
        } catch (GenerationException unavailable) {
            // 删除后任务详情可能已不可查，此时不推断上游已经停止执行。
        }
        return stopped("本地已停止，Vectron 尚未确认取消，请核对上游任务状态");
    }

    private static boolean cancelled(JsonNode task) {
        String status = task.path("status").asText();
        return "cancelled".equals(status) || "canceled".equals(status);
    }

    private static GenerationSnapshot stopped(String message) {
        return new GenerationSnapshot(GenerationJobStatus.CANCELLED, null, null, null, null, message);
    }

    @Override
    protected MediaResolver mediaResolver(WebClient gateway, GenerationJob job) {
        Map<String, String> uploaded = new HashMap<>();
        return (ref, audio) -> uploaded.computeIfAbsent((audio ? "audio:" : "image:") + ref,
                ignored -> upload(gateway, job, ref, audio));
    }

    private String upload(WebClient gateway, GenerationJob job, String ref, boolean audio) {
        String extension = ref.substring(ref.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!(audio ? AUDIO_FORMATS : IMAGE_FORMATS).contains(extension)) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    "vectronMiniMax 请使用 PNG、JPEG 图片或 MP3、WAV 音频");
        }
        byte[] data;
        try {
            data = mediaStorage.readVideoInput(ref, job.getUserId(), audio, audio ? MAX_AUDIO_BYTES : MAX_IMAGE_BYTES);
        } catch (RuntimeException unavailable) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    "无法读取参考素材，请使用站内图片或音频，图片不超过 30 MB，音频不超过 15 MB");
        }
        var form = new MultipartBodyBuilder();
        form.part("purpose", "video_generation_input");
        String filename = "input." + extension;
        form.part("file", data).filename(filename)
                .contentType(MediaTypeFactory.getMediaType(filename).orElse(MediaType.APPLICATION_OCTET_STREAM));
        JsonNode response = exchange(gateway.post().uri(UPLOAD_PATH).contentType(MediaType.MULTIPART_FORM_DATA)
                .bodyValue(form.build()), job.getJobId(), false, JsonNode.class);
        return "mm_file://" + uploadedFileId(response);
    }

    /** 文件服务可能直接返回文件对象，也可能把它放在 file 或 data 中。只接受明确的文件字段。 */
    static String uploadedFileId(JsonNode response) {
        JsonNode data = response.path("data");
        checkUploadStatus(response);
        checkUploadStatus(data);
        boolean invalidId = false;
        for (JsonNode envelope : List.of(data, response)) {
            for (String path : FILE_ID_PATHS) {
                JsonNode value = envelope.at(path);
                if (value.isMissingNode() || value.isNull()) continue;
                String id = value.asText("").strip();
                if ((value.isTextual() || value.isIntegralNumber()) && VIDEO_ID.matcher(id).matches()
                        && !"0".equals(id)) {
                    return id;
                }
                invalidId = true;
            }
        }
        String reason = invalidId ? "Vectron 返回的素材 ID 格式无效" : "Vectron 上传响应中未找到素材 ID";
        String message = uploadMessage(response);
        throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                GenerationErrorFormatter.fromProviderPayload(reason, message != null ? message : uploadMessage(data), null));
    }

    /** HTTP 成功仍可能携带业务错误。先检查错误，再读取文件 ID，避免把错误响应的请求 ID 当作素材。 */
    private static void checkUploadStatus(JsonNode node) {
        String status = node.at("/base_resp/status_code").asText("0");
        String code = node.path("code").asText("0");
        JsonNode error = node.path("error");
        boolean hasError = (error.isObject() && !error.isEmpty()) || (error.isTextual() && !error.asText().isBlank());
        boolean failed = !node.path("success").asBoolean(true) || "failed".equalsIgnoreCase(node.path("status").asText());
        boolean failedCode = code.matches("-?[0-9]+") && !"0".equals(code) && !"200".equals(code);
        if (!"0".equals(status) || failed || hasError || failedCode) {
            String detail = GenerationErrorFormatter.fromProviderPayload("Vectron 素材上传失败",
                    uploadMessage(node), hasError ? error : node);
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE, detail);
        }
    }

    private static String uploadMessage(JsonNode node) {
        String message = node.path("message").asText(node.path("msg").asText(node.path("detail").asText(null)));
        JsonNode base = node.path("base_resp");
        if (!"0".equals(base.path("status_code").asText("0"))) {
            return base.path("status_code").asText() + " " + base.path("status_msg").asText(message == null ? "" : message);
        }
        return message;
    }
}
