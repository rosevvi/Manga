package com.manga.agent.generation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.integration.ai.AgnesEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.service.MediaStorageService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/** Agnes 视频协议适配。生成提交只发一次，状态查询及结果下载可以重试。 */
@Component
@Slf4j
public class AgnesVideoProvider extends AsyncVideoProvider {
    private static final String CREATE_PATH = "/v1/videos";
    private static final String QUERY_PATH = "/agnesapi";
    public AgnesVideoProvider(VideoGenerationConfigService videoConfigs, ExternalHttpClientFactory clients,
            GenerationProperties properties, ChangeSetCodec codec, MediaStorageService mediaStorage) {
        super(videoConfigs, clients, properties, codec, mediaStorage);
    }

    @Override
    protected String rootBaseUrl(String address) { return AgnesEndpoint.rootBaseUrl(address); }

    /** 注册 Agnes 视频路由。 */
    @Override
    public GenerationProviderKey key() { return GenerationProviderKey.AGNES; }

    /** 提交已审批的参数（含文生/首尾帧/多模态参考），解析参考素材间隙及正式提交前实时检查取消状态。 */
    @Override
    public GenerationSubmission submit(GenerationJob job) {
        try {
            checkNotCancelledBeforeSubmit(job);
            ResolvedAiProviderConfig config = resolve(job);
            var input = codec.read(job.getRequestJson(), VideoGenerationChange.class);
            if (!input.model().equals(config.defaultModel())) throw new GenerationException(GenerationError.AUTHENTICATION);
            VideoRequest request = buildVideoRequest(job, input, job.getUserId());
            checkNotCancelledBeforeSubmit(job);
            VideoResponse response = exchange(client(config).post().uri(CREATE_PATH)
                    .contentType(MediaType.APPLICATION_JSON).bodyValue(request), job.getJobId(), true, VideoResponse.class);
            if (response.videoId() == null || !VIDEO_ID.matcher(response.videoId()).matches()) {
                log.warn("Agnes video submit invalid videoId jobId={} videoIdPresent={} videoIdLength={} status={}",
                        job.getJobId(), response.videoId() != null,
                        response.videoId() == null ? 0 : response.videoId().length(), safeStatus(response.status()));
                String detail = GenerationErrorFormatter.fromProviderPayload("供应商未返回有效的 video_id",
                        response.message(), response.error());
                throw new GenerationException(GenerationError.SUBMISSION_UNKNOWN, detail);
            }
            return new GenerationSubmission(response.videoId(), snapshot(response, job.getStatus()));
        } catch (GenerationSubmissionAbortedException aborted) {
            return cancelledBeforeSubmit();
        }
    }

    /** 用冻结模型及供应商视频 ID 读取事实，忽略供应商内部进度字段。 */
    @Override
    public GenerationSnapshot query(GenerationJob job) {
        ResolvedAiProviderConfig config = resolve(job);
        var input = codec.read(job.getRequestJson(), VideoGenerationChange.class);
        if (job.getProviderJobId() == null || !VIDEO_ID.matcher(job.getProviderJobId()).matches()) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        VideoResponse response = exchange(client(config).get().uri(builder -> builder.path(QUERY_PATH)
                .queryParam("video_id", job.getProviderJobId()).queryParam("model_name", input.model()).build()),
                job.getJobId(), false, VideoResponse.class);
        return snapshot(response, job.getStatus());
    }

    /** 只采用已知状态，排队报告不能使运行中的平台作业倒退。 */
    static GenerationSnapshot snapshot(VideoResponse result, GenerationJobStatus current) {
        Integer progress = result.progress();
        return switch (Objects.toString(result.status(), "")) {
            case "queued", "pending", "submitted" -> new GenerationSnapshot(
                    current == GenerationJobStatus.RUNNING ? current : GenerationJobStatus.SUBMITTED, progress, null, null);
            case "in_progress", "processing", "running" -> new GenerationSnapshot(GenerationJobStatus.RUNNING, progress, null, null);
            case "completed", "succeeded" -> new GenerationSnapshot(GenerationJobStatus.MATERIALIZING, progress, null, null,
                    resultUri(result.url()).toString());
            case "failed" -> new GenerationSnapshot(GenerationJobStatus.FAILED, progress, null, GenerationError.FAILED, null,
                    GenerationErrorFormatter.fromProviderPayload("供应商视频生成失败", result.message(), result.error()));
            case "cancelled", "canceled" -> new GenerationSnapshot(GenerationJobStatus.CANCELLED, progress, null, null);
            default -> {
                log.warn("Agnes video unknown status status={}", safeStatus(result.status()));
                throw new GenerationException(GenerationError.PROTOCOL,
                        "供应商返回未知视频任务状态：" + safeStatus(result.status()));
            }
        };
    }

    private static String safeStatus(String status) {
        if (status == null) return "null";
        return status.length() <= 32 ? status : status.substring(0, 32);
    }

    /** 按生成模式拼装 Agnes 出站请求，并在提交前解析本地媒体或刷新 OSS 签名地址。 */
    private VideoRequest buildVideoRequest(GenerationJob job, VideoGenerationChange input, long userId) {
        VideoGenerationMode mode = input.resolvedMode();
        int[] remainingLocalBytes = { MAX_LOCAL_MEDIA_TOTAL_BYTES };
        String firstFrame = null;
        String lastFrame = null;
        List<String> images = null;
        List<String> audios = null;
        if (mode == VideoGenerationMode.KEYFRAME) {
            firstFrame = resolveMediaInput(job, input.firstFrameImage(), userId, false, remainingLocalBytes);
            lastFrame = resolveMediaInput(job, input.lastFrameImage(), userId, false, remainingLocalBytes);
        } else if (mode == VideoGenerationMode.REFERENCE) {
            images = resolveMediaList(job, input.referenceImages(), userId, false, remainingLocalBytes);
            audios = resolveMediaList(job, input.referenceAudios(), userId, true, remainingLocalBytes);
        }
        String compiledPrompt = compileVideoPrompt(job, input.prompt(), mode);
        return new VideoRequest(
                input.model(),
                compiledPrompt,
                mode.apiValue(),
                Integer.toString(input.seconds()),
                input.output() == null ? AgnesVideoModel.SIZE : input.output().resolution(),
                input.output() == null ? null : input.output().seed(),
                input.aspectRatio(),
                firstFrame,
                lastFrame,
                images,
                audios);
    }

    /** 出站 JSON 只包含当前模式允许的生成参数，null 字段自动省略避免触发模式互斥校验。 */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private record VideoRequest(
            /** 模型。 */ String model,
            /** 用户审批过的提示词。 */ String prompt,
            /** 生成模式（text / keyframe / reference）。 */ String mode,
            /** 字符串表示的输出秒数。 */ String seconds,
            /** 输出分辨率。 */ String size,
            /** 可选随机种子。 */ Integer seed,
            /** 输出画幅。 */ @JsonProperty("aspect_ratio") String aspectRatio,
            /** 首帧图（仅 keyframe 模式）。 */ @JsonProperty("first_frame") String firstFrame,
            /** 尾帧图（仅 keyframe 模式）。 */ @JsonProperty("last_frame") String lastFrame,
            /** 普通参考图列表（仅 reference 模式）。 */ List<String> images,
            /** 参考音频列表（仅 reference 模式）。 */ List<String> audios) { }

    /** Agnes 提交和状态查询所需的最小响应。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    record VideoResponse(
            /** 查询标识。 */ @JsonProperty("video_id") String videoId,
            /** 对外状态。 */ String status,
            /** 对外进度。 */ Integer progress,
            /** 完成后的下载地址。 */ String url,
            /** 供应商可选错误说明。 */ String message,
            /** 供应商可选错误对象或文本。 */ JsonNode error) { }
}
