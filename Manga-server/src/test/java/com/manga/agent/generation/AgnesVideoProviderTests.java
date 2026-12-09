package com.manga.agent.generation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.CreativeEventService;
import com.manga.agent.application.CreativeIdentifierGenerator;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.config.CreativeRuntimeProperties;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.execution.CreativeRuntimeInstanceIdentity;
import com.manga.agent.state.AgentStateSessionService;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import com.manga.common.enums.ModelCallTimeout;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.AiProviderConfig;
import com.manga.entity.CreativeRun;
import com.manga.entity.GenerationJob;
import com.manga.integration.ai.AgnesEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.repository.AiProviderConfigRepository;
import com.manga.repository.CreativeDispatchOutboxRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import com.manga.repository.GenerationJobRepository;
import com.manga.repository.GenerationMediaObjectRepository;
import com.manga.service.AiProviderConfigService;
import com.manga.service.MediaStorageService;
import com.manga.service.ProjectAssetService;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.client.reactive.MockClientHttpRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 覆盖异步提交、查询协议及下载边界，使用本地 HTTP 替身。 */
class AgnesVideoProviderTests {
    private static final long USER_ID = 8L;
    private static final long CONFIG_ID = 12L;
    private static final String VIDEO_URL = "https://platform-outputs.agnes-ai.space/video.mp4";

    @Test
    void submitsAndPollsByVideoIdAndFrozenModel() {
        var videoConfigs = mock(VideoGenerationConfigService.class);
        var clients = mock(ExternalHttpClientFactory.class);
        var config = new ResolvedAiProviderConfig(CONFIG_ID, AiProviderType.AGNES, AgnesEndpoint.BASE_URL,
                AgnesVideoModel.FLASH.id(), "test-only", AiProxyType.NONE, null, null, null, null);
        when(videoConfigs.resolve(CONFIG_ID, USER_ID)).thenReturn(config);
        var requests = new ArrayList<String>();
        var client = WebClient.builder().baseUrl(AgnesEndpoint.BASE_URL).exchangeFunction(request -> {
            assertThat(request.headers().getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer test-only");
            requests.add(request.method() + " " + request.url());
            String body = requests.size() == 1
                    ? """
                    {"video_id":"video_test","id":"task_not_for_polling","status":"queued","progress":0}
                    """
                    : """
                    {"status":"completed","progress":100,"internal_status":"pending","url":"%s"}
                    """.formatted(VIDEO_URL);
            return Mono.just(ClientResponse.create(HttpStatus.OK).header(HttpHeaders.CONTENT_TYPE, "application/json")
                    .body(body).build());
        }).build();
        when(clients.createBoundedWebClient(eq(AgnesEndpoint.BASE_URL), any(), any(), anyInt())).thenReturn(client);
        try (var validatorFactory = Validation.buildDefaultValidatorFactory()) {
            var codec = new ChangeSetCodec(new ObjectMapper(), validatorFactory.getValidator());
            var snapshot = GenerationConfigSnapshot.from(config);
            var request = new VideoGenerationChange(2L, CONFIG_ID, "Camera moves slowly", 5, "9:16",
                    config.defaultModel(), snapshot);
            var job = GenerationJob.builder().userId(USER_ID).configId(CONFIG_ID).status(GenerationJobStatus.SUBMITTING)
                    .configSnapshotJson(codec.write(snapshot)).requestJson(codec.write(request)).build();
            var provider = new AgnesVideoProvider(videoConfigs, clients, null, codec, null);
            assertThat(provider.idempotentSubmission()).isFalse();
            var submitted = provider.submit(job);
            assertThat(submitted.providerJobId()).isEqualTo("video_test");
            assertThat(submitted.snapshot().status()).isEqualTo(GenerationJobStatus.SUBMITTED);
            job.setStatus(GenerationJobStatus.SUBMITTED);
            job.setProviderJobId(submitted.providerJobId());
            assertThat(provider.query(job).resultUrl()).isEqualTo(VIDEO_URL);
            assertThat(requests).containsExactlyElementsOf(List.of(
                    "POST https://apihub.agnes-ai.com/v1/videos",
                    "GET https://apihub.agnes-ai.com/agnesapi?video_id=video_test&model_name=agnes-video-2.5-flash"));
        }
    }

    @Test
    void submitsAndPollsUsingConfiguredCustomGatewayAndModel() {
        var repository = mock(AiProviderConfigRepository.class);
        var aiConfigs = mock(AiProviderConfigService.class);
        var videoConfigs = new VideoGenerationConfigService(repository, aiConfigs, null);
        var clients = mock(ExternalHttpClientFactory.class);
        String customBaseUrl = "https://api.agnes-ai.cn/v1";
        String customRootUrl = "https://api.agnes-ai.cn";
        String customModel = "agnes-video-cn-custom";
        String customResultUrl = "https://cdn.agnes-ai.cn/videos/result?token=ok";

        var saved = AiProviderConfig.builder().id(CONFIG_ID).name("Agnes 国内视频")
                .providerType(AiProviderType.AGNES).modelType(AiModelType.VIDEO).enabled(true)
                .baseUrl(customBaseUrl).defaultModel(customModel).apiKeyCiphertext("cipher").build();
        when(repository.findAllOwnedBy(USER_ID)).thenReturn(List.of(saved));
        var options = videoConfigs.options(USER_ID);
        assertThat(options).hasSize(1);
        assertThat(options.getFirst().model()).isEqualTo(customModel);

        var config = new ResolvedAiProviderConfig(CONFIG_ID, AiProviderType.AGNES, customBaseUrl,
                customModel, "test-cn-key", AiProxyType.NONE, null, null, null, null);
        when(aiConfigs.resolveOwned(USER_ID, CONFIG_ID, AiModelType.VIDEO)).thenReturn(Optional.of(config));

        var requests = new ArrayList<String>();
        var client = WebClient.builder().baseUrl(customRootUrl).exchangeFunction(request -> {
            assertThat(request.headers().getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer test-cn-key");
            requests.add(request.method() + " " + request.url());
            String body = requests.size() == 1
                    ? """
                    {"video_id":"video_cn","status":"queued","progress":0}
                    """
                    : """
                    {"status":"completed","progress":100,"url":"%s"}
                    """.formatted(customResultUrl);
            return Mono.just(ClientResponse.create(HttpStatus.OK).header(HttpHeaders.CONTENT_TYPE, "application/json")
                    .body(body).build());
        }).build();
        when(clients.createBoundedWebClient(eq(customRootUrl), any(), any(), anyInt())).thenReturn(client);
        try (var validatorFactory = Validation.buildDefaultValidatorFactory()) {
            var codec = new ChangeSetCodec(new ObjectMapper(), validatorFactory.getValidator());
            var snapshot = GenerationConfigSnapshot.from(config);
            var request = new VideoGenerationChange(2L, CONFIG_ID, "Slow push in", 5, "16:9",
                    customModel, snapshot);
            var job = GenerationJob.builder().userId(USER_ID).configId(CONFIG_ID).status(GenerationJobStatus.SUBMITTING)
                    .configSnapshotJson(codec.write(snapshot)).requestJson(codec.write(request)).build();
            var provider = new AgnesVideoProvider(videoConfigs, clients, null, codec, null);
            var submitted = provider.submit(job);
            job.setStatus(GenerationJobStatus.SUBMITTED);
            job.setProviderJobId(submitted.providerJobId());
            assertThat(provider.query(job).resultUrl()).isEqualTo(customResultUrl);
            assertThat(requests).containsExactly(
                    "POST https://api.agnes-ai.cn/v1/videos",
                    "GET https://api.agnes-ai.cn/agnesapi?video_id=video_cn&model_name=agnes-video-cn-custom");
        }
    }

    @Test
    void validatesDownloadUrlFormatWithoutHostAllowlist() {
        assertThat(AgnesVideoProvider.resultUri("https://cdn.agnes-ai.cn:8443/download?id=123").toString())
                .isEqualTo("https://cdn.agnes-ai.cn:8443/download?id=123");
        assertThatThrownBy(() -> AgnesVideoProvider.resultUri("ftp://cdn.agnes-ai.cn/video.mp4"))
                .isInstanceOf(GenerationException.class);
        assertThatThrownBy(() -> AgnesVideoProvider.resultUri("https://user:pass@cdn.agnes-ai.cn/video.mp4"))
                .isInstanceOf(GenerationException.class);
        assertThatThrownBy(() -> AgnesVideoProvider.resultUri("https://cdn.agnes-ai.cn/video.mp4#frag"))
                .isInstanceOf(GenerationException.class);
    }

    @Test
    void surfacesUpstreamErrorDirectlyAndFailsWithoutManualReconciliation() throws Exception {
        var videoConfigs = mock(VideoGenerationConfigService.class);
        var clients = mock(ExternalHttpClientFactory.class);
        var config = new ResolvedAiProviderConfig(CONFIG_ID, AiProviderType.AGNES, AgnesEndpoint.BASE_URL,
                AgnesVideoModel.FLASH.id(), "test-only", AiProxyType.NONE, null, null, null, null);
        when(videoConfigs.resolve(CONFIG_ID, USER_ID)).thenReturn(config);
        var client = WebClient.builder().baseUrl(AgnesEndpoint.BASE_URL).exchangeFunction(request ->
                Mono.just(ClientResponse.create(HttpStatus.SERVICE_UNAVAILABLE)
                        .header(HttpHeaders.CONTENT_TYPE, "application/json")
                        .body("""
                                {"code":"video_queue_full","message":"video queue is full, please retry later"}
                                """)
                        .build())).build();
        when(clients.createBoundedWebClient(eq(AgnesEndpoint.BASE_URL), any(), any(), anyInt())).thenReturn(client);

        try (var validatorFactory = Validation.buildDefaultValidatorFactory()) {
            var mapper = new ObjectMapper();
            var codec = new ChangeSetCodec(mapper, validatorFactory.getValidator());
            var snapshot = GenerationConfigSnapshot.from(config);
            var request = new VideoGenerationChange(2L, CONFIG_ID, "Camera moves slowly", 5, "9:16",
                    config.defaultModel(), snapshot);
            var job = GenerationJob.builder()
                    .jobId("job-503").runId("run-503").stepId("step-503")
                    .userId(USER_ID).configId(CONFIG_ID).status(GenerationJobStatus.SUBMITTING)
                    .ownerInstanceId("node-1").ownerEpoch(1L).leaseUntil(LocalDateTime.now().plusMinutes(5)).attempts(1)
                    .configSnapshotJson(codec.write(snapshot)).requestJson(codec.write(request))
                    .build();
            var provider = new AgnesVideoProvider(videoConfigs, clients, null, codec, null);

            GenerationException caught = null;
            try {
                provider.submit(job);
            } catch (GenerationException exception) {
                caught = exception;
            }
            assertThat(caught).isNotNull();
            assertThat(caught.displayMessage())
                    .contains("HTTP 503")
                    .contains("video_queue_full")
                    .contains("video queue is full, please retry later");

            var jobRepo = mock(GenerationJobRepository.class);
            var runRepo = mock(CreativeRunRepository.class);
            var stepRepo = mock(CreativeStepRepository.class);
            when(runRepo.lockByRunId("run-503")).thenReturn(CreativeRun.builder()
                    .runId("run-503").status(CreativeRunStatus.WAITING)
                    .operationType(CreativeOperationType.GENERATE_SHOT_VIDEO).build());
            when(jobRepo.lock("job-503")).thenReturn(job);

            var properties = new GenerationProperties(4, 40, 20, 4, 2, Duration.ofMinutes(20), Duration.ofSeconds(10),
                    Duration.ofMinutes(5), Duration.ofHours(24), Duration.ofSeconds(15), 1024 * 1024,
                    Duration.ofMinutes(5), "", Duration.ofMinutes(5));
            var service = new GenerationJobService(
                    jobRepo, runRepo, stepRepo, mock(CreativeDispatchOutboxRepository.class),
                    mock(CreativeEventService.class), mock(AgentStateSessionService.class),
                    mock(CreativeIdentifierGenerator.class), mock(CreativeRuntimeInstanceIdentity.class),
                    mock(CreativeRuntimeProperties.class), properties, mock(GenerationProviderRegistry.class),
                    mock(ImageGenerationConfigService.class), videoConfigs, codec,
                    mock(ApplicationEventPublisher.class), mock(GenerationMediaObjectRepository.class),
                    mock(GenerationCleanupProperties.class), mock(ProjectAssetService.class));

            service.failed(job, caught.error(), caught.displayMessage());
            assertThat(job.getStatus()).isEqualTo(GenerationJobStatus.FAILED);
            assertThat(job.getErrorMessage()).contains("HTTP 503").contains("video_queue_full");
            assertThat(job.getFinishedAt()).isNotNull();
            verify(jobRepo).submission(eq("job-503"), eq(SubmissionStatus.DONE), anyString());
        }

        String redacted = GenerationErrorFormatter.fromHttpResponse(401,
                "{\"error\":{\"message\":\"Invalid key Bearer sk-secret123456789 at https://example.com/a.png?X-Goog-Signature=abc\"}}");
        assertThat(redacted).contains("HTTP 401").doesNotContain("sk-secret123456789").doesNotContain("X-Goog-Signature=abc");

        String htmlError = GenerationErrorFormatter.fromHttpResponse(502, "<html><body>502 Bad Gateway</body></html>");
        assertThat(htmlError).contains("HTTP 502").doesNotContain("<html>");
    }

    @Test
    void usesCalmRetryCopyAndHonorsConfiguredModelCallTimeout() throws Exception {
        assertThat(SynchronousImageProvider.resolveRequestTimeout(ModelCallTimeout.MINUTES_30, Duration.ofMinutes(5)))
                .isEqualTo(Duration.ofMinutes(30));
        assertThat(SynchronousImageProvider.resolveRequestTimeout(ModelCallTimeout.HOURS_2, Duration.ofMinutes(5)))
                .isEqualTo(Duration.ofHours(2));
        assertThat(SynchronousImageProvider.resolveRequestTimeout(ModelCallTimeout.UNLIMITED, Duration.ofMinutes(5)))
                .isEqualTo(SynchronousImageProvider.UNLIMITED_SYNC_HTTP_TIMEOUT);

        var jobRepo = mock(GenerationJobRepository.class);
        var runRepo = mock(CreativeRunRepository.class);
        var stepRepo = mock(CreativeStepRepository.class);
        var videoConfigs = mock(VideoGenerationConfigService.class);
        when(runRepo.lockByRunId("run-poll")).thenReturn(CreativeRun.builder()
                .runId("run-poll").status(CreativeRunStatus.WAITING)
                .operationType(CreativeOperationType.GENERATE_SHOT_VIDEO).build());

        var pollingJob = GenerationJob.builder()
                .jobId("job-poll").runId("run-poll").stepId("step-poll")
                .userId(USER_ID).configId(CONFIG_ID).status(GenerationJobStatus.SUBMITTED)
                .ownerInstanceId("node-1").ownerEpoch(1L).leaseUntil(LocalDateTime.now().plusMinutes(5)).attempts(1)
                .build();
        when(jobRepo.lock("job-poll")).thenReturn(pollingJob);

        var savingJob = GenerationJob.builder()
                .jobId("job-save").runId("run-poll").stepId("step-poll")
                .userId(USER_ID).configId(CONFIG_ID).status(GenerationJobStatus.MATERIALIZING)
                .ownerInstanceId("node-1").ownerEpoch(1L).leaseUntil(LocalDateTime.now().plusMinutes(5)).attempts(1)
                .build();
        when(jobRepo.lock("job-save")).thenReturn(savingJob);

        try (var validatorFactory = Validation.buildDefaultValidatorFactory()) {
            var codec = new ChangeSetCodec(new ObjectMapper(), validatorFactory.getValidator());
            var properties = new GenerationProperties(4, 40, 20, 4, 2, Duration.ofMinutes(20), Duration.ofSeconds(10),
                    Duration.ofMinutes(5), Duration.ofHours(24), Duration.ofSeconds(15), 1024 * 1024,
                    Duration.ofMinutes(5), "", Duration.ofMinutes(5));
            var service = new GenerationJobService(
                    jobRepo, runRepo, stepRepo, mock(CreativeDispatchOutboxRepository.class),
                    mock(CreativeEventService.class), mock(AgentStateSessionService.class),
                    mock(CreativeIdentifierGenerator.class), mock(CreativeRuntimeInstanceIdentity.class),
                    mock(CreativeRuntimeProperties.class), properties, mock(GenerationProviderRegistry.class),
                    mock(ImageGenerationConfigService.class), videoConfigs, codec,
                    mock(ApplicationEventPublisher.class), mock(GenerationMediaObjectRepository.class),
                    mock(GenerationCleanupProperties.class), mock(ProjectAssetService.class));

            service.failed(pollingJob, GenerationError.TRANSIENT, "请求供应商超时，未收到响应");
            assertThat(pollingJob.getStatus()).isEqualTo(GenerationJobStatus.SUBMITTED);
            assertThat(pollingJob.getErrorMessage()).isEqualTo("模型仍在生成中，进度同步稍慢，请耐心等待");

            service.failed(savingJob, GenerationError.STORAGE, "请求供应商超时，未收到响应");
            assertThat(savingJob.getStatus()).isEqualTo(GenerationJobStatus.MATERIALIZING);
            assertThat(savingJob.getErrorMessage()).isEqualTo("内容已生成，下载稍有波动，正在自动重试保存");
        }
    }

    @Test
    void submitsKeyframeAndMultimodalReferenceRequestsWithResolvedMedia() throws Exception {
        var videoConfigs = mock(VideoGenerationConfigService.class);
        var clients = mock(ExternalHttpClientFactory.class);
        var mediaStorage = mock(MediaStorageService.class);
        var config = new ResolvedAiProviderConfig(CONFIG_ID, AiProviderType.AGNES, "https://api.agnes-ai.cn/v1",
                AgnesVideoModel.FLASH.id(), "cn-key", AiProxyType.NONE, null, null, null, null);
        when(videoConfigs.resolve(CONFIG_ID, USER_ID)).thenReturn(config);

        when(mediaStorage.resolveExternalMediaForProvider(eq("/uploads/video-keyframes/start.png"), eq(USER_ID), eq(false), anyInt()))
                .thenReturn(new MediaStorageService.ResolvedProviderMedia("data:image/png;base64,U1RBUlQ=", 128));
        when(mediaStorage.resolveExternalMediaForProvider(eq("https://cdn.example.com/end.jpg"), eq(USER_ID), eq(false), anyInt()))
                .thenReturn(new MediaStorageService.ResolvedProviderMedia("https://cdn.example.com/end.jpg", 0));
        when(mediaStorage.resolveExternalMediaForProvider(eq("/uploads/video-refs/hero.png"), eq(USER_ID), eq(false), anyInt()))
                .thenReturn(new MediaStorageService.ResolvedProviderMedia("data:image/png;base64,SEVSTw==", 256));
        when(mediaStorage.resolveExternalMediaForProvider(eq("/uploads/video-audios/voice.mp3"), eq(USER_ID), eq(true), anyInt()))
                .thenReturn(new MediaStorageService.ResolvedProviderMedia("data:audio/mpeg;base64,Vk9JQ0U=", 512));

        var capturedBodies = new ArrayList<String>();
        var client = WebClient.builder().baseUrl("https://api.agnes-ai.cn").exchangeFunction(request -> {
            var mockRequest = new MockClientHttpRequest(request.method(), request.url());
            var bodyRef = new AtomicReference<String>("");
            request.body().insert(mockRequest, new org.springframework.web.reactive.function.BodyInserter.Context() {
                @Override
                public List<org.springframework.http.codec.HttpMessageWriter<?>> messageWriters() {
                    return org.springframework.web.reactive.function.client.ExchangeStrategies.withDefaults().messageWriters();
                }

                @Override
                public Optional<org.springframework.http.server.reactive.ServerHttpRequest> serverRequest() {
                    return Optional.empty();
                }

                @Override
                public java.util.Map<String, Object> hints() {
                    return java.util.Map.of();
                }
            }).block();
            String bodyText = DataBufferUtils.join(mockRequest.getBody())
                    .map(buffer -> {
                        byte[] bytes = new byte[buffer.readableByteCount()];
                        buffer.read(bytes);
                        DataBufferUtils.release(buffer);
                        return new String(bytes, StandardCharsets.UTF_8);
                    }).defaultIfEmpty("").block();
            bodyRef.set(bodyText);
            capturedBodies.add(bodyRef.get());
            return Mono.just(ClientResponse.create(HttpStatus.OK).header(HttpHeaders.CONTENT_TYPE, "application/json")
                    .body("{\"video_id\":\"video_multi\",\"status\":\"queued\",\"progress\":0}").build());
        }).build();
        when(clients.createBoundedWebClient(eq("https://api.agnes-ai.cn"), any(), any(), anyInt())).thenReturn(client);

        try (var validatorFactory = Validation.buildDefaultValidatorFactory()) {
            var mapper = new ObjectMapper();
            var codec = new ChangeSetCodec(mapper, validatorFactory.getValidator());
            var snapshot = GenerationConfigSnapshot.from(config);
            var provider = new AgnesVideoProvider(videoConfigs, clients, null, codec, mediaStorage);

            // 1. 首尾帧模式：发送 mode=keyframe + first_frame + last_frame，不含 images/audios
            var keyframeChange = new VideoGenerationChange(2L, CONFIG_ID, "Smooth morph", 5, "16:9",
                    config.defaultModel(), snapshot, VideoGenerationMode.KEYFRAME,
                    "/uploads/video-keyframes/start.png", "https://cdn.example.com/end.jpg", null, null);
            var keyframeJob = GenerationJob.builder().jobId("job-kf").userId(USER_ID).configId(CONFIG_ID)
                    .status(GenerationJobStatus.SUBMITTING)
                    .configSnapshotJson(codec.write(snapshot)).requestJson(codec.write(keyframeChange)).build();
            assertThat(provider.submit(keyframeJob).providerJobId()).isEqualTo("video_multi");

            // 2. 普通参考图 + 参考音频模式：发送 mode=reference + images + audios，并验证分模块标签剥离与 @ 标记编译
            String modularPrompt = """
                    [Visual Style & Tone] Modern Chinese xianxia anime.
                    [Subject & Appearance] Animate @Picture1 smoothly in moonlit courtyard.
                    [Audio & SFX] Sync resonant bell with @Audio1.
                    """;
            var refChange = new VideoGenerationChange(2L, CONFIG_ID, modularPrompt, 8, "16:9",
                    config.defaultModel(), snapshot, VideoGenerationMode.REFERENCE,
                    null, null, List.of("/uploads/video-refs/hero.png"), List.of("/uploads/video-audios/voice.mp3"));
            var refJob = GenerationJob.builder().jobId("job-ref").userId(USER_ID).configId(CONFIG_ID)
                    .status(GenerationJobStatus.SUBMITTING)
                    .configSnapshotJson(codec.write(snapshot)).requestJson(codec.write(refChange)).build();
            assertThat(provider.submit(refJob).providerJobId()).isEqualTo("video_multi");

            assertThat(capturedBodies).hasSize(2);
            JsonNode kfJson = mapper.readTree(capturedBodies.get(0));
            assertThat(kfJson.path("mode").asText()).isEqualTo("keyframe");
            assertThat(kfJson.path("first_frame").asText()).isEqualTo("data:image/png;base64,U1RBUlQ=");
            assertThat(kfJson.path("last_frame").asText()).isEqualTo("https://cdn.example.com/end.jpg");
            assertThat(kfJson.has("images")).isFalse();
            assertThat(kfJson.has("audios")).isFalse();

            JsonNode refJson = mapper.readTree(capturedBodies.get(1));
            assertThat(refJson.path("mode").asText()).isEqualTo("reference");
            assertThat(refJson.path("prompt").asText())
                    .isEqualTo("Modern Chinese xianxia anime. Animate <Picture 1> smoothly in moonlit courtyard. Sync resonant bell with <Audio 1>.");
            assertThat(refJson.path("images").get(0).asText()).isEqualTo("data:image/png;base64,SEVSTw==");
            assertThat(refJson.path("audios").get(0).asText()).isEqualTo("data:audio/mpeg;base64,Vk9JQ0U=");
            assertThat(refJson.has("first_frame")).isFalse();
            assertThat(refJson.has("last_frame")).isFalse();
        }
    }

    @Test
    void enforcesVideoModeMutualExclusivityAndMediaLimits() {
        var repository = mock(AiProviderConfigRepository.class);
        var aiConfigs = mock(AiProviderConfigService.class);
        var videoConfigs = new VideoGenerationConfigService(repository, aiConfigs, null);
        var flashConfig = new ResolvedAiProviderConfig(CONFIG_ID, AiProviderType.AGNES, "https://api.agnes-ai.cn/v1",
                AgnesVideoModel.FLASH.id(), "key", AiProxyType.NONE, null, null, null, null);
        var stdConfig = new ResolvedAiProviderConfig(CONFIG_ID + 1, AiProviderType.AGNES, "https://api.agnes-ai.cn/v1",
                AgnesVideoModel.STANDARD.id(), "key", AiProxyType.NONE, null, null, null, null);
        when(aiConfigs.resolveOwned(USER_ID, CONFIG_ID, AiModelType.VIDEO)).thenReturn(Optional.of(flashConfig));
        when(aiConfigs.resolveOwned(USER_ID, CONFIG_ID + 1, AiModelType.VIDEO)).thenReturn(Optional.of(stdConfig));

        // 历史纯文本提案保持兼容相等
        var legacy = new VideoGenerationChange(2L, CONFIG_ID, "Pure text", 5, "16:9",
                flashConfig.defaultModel(), GenerationConfigSnapshot.from(flashConfig));
        assertThat(videoConfigs.canonicalize(legacy, USER_ID)).isEqualTo(legacy);

        // 首尾帧和参考素材混用必须拒绝
        var mixed = new VideoGenerationChange(2L, CONFIG_ID, "Mixed", 5, "16:9", null, null,
                VideoGenerationMode.KEYFRAME, "/uploads/a.png", null, List.of("/uploads/b.png"), null);
        assertThatThrownBy(() -> videoConfigs.canonicalize(mixed, USER_ID)).isInstanceOf(BusinessException.class);

        // 首尾帧模式缺少首尾帧必须拒绝
        var emptyKeyframe = new VideoGenerationChange(2L, CONFIG_ID, "Empty kf", 5, "16:9", null, null,
                VideoGenerationMode.KEYFRAME, null, null, null, null);
        assertThatThrownBy(() -> videoConfigs.canonicalize(emptyKeyframe, USER_ID)).isInstanceOf(BusinessException.class);

        // 参考模式缺少图和音频必须拒绝
        var emptyRef = new VideoGenerationChange(2L, CONFIG_ID, "Empty ref", 5, "16:9", null, null,
                VideoGenerationMode.REFERENCE, null, null, null, null);
        assertThatThrownBy(() -> videoConfigs.canonicalize(emptyRef, USER_ID)).isInstanceOf(BusinessException.class);

        // Flash 6 张参考图拒绝，标准版 6 张通过
        var sixImages = List.of("/uploads/1.png", "/uploads/2.png", "/uploads/3.png", "/uploads/4.png", "/uploads/5.png", "/uploads/6.png");
        var flashTooMany = new VideoGenerationChange(2L, CONFIG_ID, "Too many", 5, "16:9", null, null,
                VideoGenerationMode.REFERENCE, null, null, sixImages, null);
        assertThatThrownBy(() -> videoConfigs.canonicalize(flashTooMany, USER_ID)).isInstanceOf(BusinessException.class);

        var stdSix = new VideoGenerationChange(2L, CONFIG_ID + 1, "Six ok", 5, "16:9", null, null,
                VideoGenerationMode.REFERENCE, null, null, sixImages, List.of("/uploads/a.mp3"));
        var canonicalStd = videoConfigs.canonicalize(stdSix, USER_ID);
        assertThat(canonicalStd.mode()).isEqualTo(VideoGenerationMode.REFERENCE);
        assertThat(canonicalStd.referenceImages()).hasSize(6);
        assertThat(canonicalStd.referenceAudios()).containsExactly("/uploads/a.mp3");

        // 超过 3 段音频拒绝
        var fourAudios = new VideoGenerationChange(2L, CONFIG_ID + 1, "Four audios", 5, "16:9", null, null,
                VideoGenerationMode.REFERENCE, null, null, null,
                List.of("/uploads/1.mp3", "/uploads/2.mp3", "/uploads/3.mp3", "/uploads/4.mp3"));
        assertThatThrownBy(() -> videoConfigs.canonicalize(fourAudios, USER_ID)).isInstanceOf(BusinessException.class);

        // 路径穿越拒绝
        var traversal = new VideoGenerationChange(2L, CONFIG_ID, "Bad path", 5, "16:9", null, null,
                VideoGenerationMode.KEYFRAME, "/uploads/../secret.png", null, null, null);
        assertThatThrownBy(() -> videoConfigs.canonicalize(traversal, USER_ID)).isInstanceOf(BusinessException.class);
    }
}
