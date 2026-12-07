package com.manga.agent.generation;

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
import com.manga.service.ProjectAssetService;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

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
            var provider = new AgnesVideoProvider(videoConfigs, clients, null, codec);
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
        var videoConfigs = new VideoGenerationConfigService(repository, aiConfigs);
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
            var provider = new AgnesVideoProvider(videoConfigs, clients, null, codec);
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
            var provider = new AgnesVideoProvider(videoConfigs, clients, null, codec);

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
}
