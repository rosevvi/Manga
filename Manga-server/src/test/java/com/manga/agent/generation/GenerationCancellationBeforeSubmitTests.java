package com.manga.agent.generation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import com.manga.config.properties.ExternalHttpProperties;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.CreativeRun;
import com.manga.entity.GenerationJob;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.GenerationJobRepository;
import com.manga.service.AiProviderConfigService;
import com.manga.service.MediaStorageService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 覆盖参考素材上传间隙与正式提交生成请求前的实时取消探测，确保用户点击停止后不再发起计费生成。 */
class GenerationCancellationBeforeSubmitTests {

    private HttpServer server;
    private String baseUrl;
    private Map<String, Consumer<HttpExchange>> routes;
    private List<String> requestedPaths;
    private ValidatorFactory validatorFactory;
    private ChangeSetCodec codec;
    private ExternalHttpClientFactory clients;
    private AiProviderConfigService configService;
    private VideoGenerationConfigService videoConfigs;
    private MediaStorageService mediaStorage;
    private GenerationProperties properties;

    /** 初始化嵌入式 HTTP 桩服务与视频供应商公共依赖。 */
    @BeforeEach
    void setUp() throws Exception {
        routes = new ConcurrentHashMap<>();
        requestedPaths = Collections.synchronizedList(new ArrayList<>());
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            requestedPaths.add(exchange.getRequestMethod() + " " + path);
            Consumer<HttpExchange> handler = routes.get(path);
            if (handler == null) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            handler.accept(exchange);
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();

        validatorFactory = Validation.buildDefaultValidatorFactory();
        codec = new ChangeSetCodec(new ObjectMapper(), validatorFactory.getValidator());
        clients = new ExternalHttpClientFactory(new ExternalHttpProperties(Duration.ofSeconds(5), Duration.ofSeconds(15)));
        configService = mock(AiProviderConfigService.class);
        videoConfigs = new VideoGenerationConfigService(null, configService, null);
        mediaStorage = mock(MediaStorageService.class);
        properties = new GenerationProperties(
                4, 40, 20, 4, 2,
                Duration.ofMinutes(20), Duration.ofSeconds(10), Duration.ofMinutes(5),
                Duration.ofHours(24), Duration.ofSeconds(15), 20_971_520,
                Duration.ofMinutes(5), "", Duration.ofMinutes(5));
    }

    /** 关闭嵌入式 HTTP 桩服务与校验器工厂。 */
    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
        if (validatorFactory != null) {
            validatorFactory.close();
        }
    }

    /** 验证 APIMart 在第 1 张参考图上传期间被停止后，不再上传第 2 张素材也不再提交视频生成请求。 */
    @Test
    void apiMartVideoAbortsBetweenReferenceUploadsWithoutSubmittingGeneration() {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        routes.put("/v1/uploads/images", exchange -> {
            cancelled.set(true);
            writeJson(exchange, 200, "{\"url\":\"" + baseUrl + "/cdn/uploaded-1.png\"}");
        });
        routes.put("/v1/videos/generations", exchange -> writeJson(exchange, 200,
                "{\"code\":200,\"data\":[{\"status\":\"submitted\",\"task_id\":\"should_not_run\"}]}"));

        ResolvedAiProviderConfig config = new ResolvedAiProviderConfig(
                3L, AiProviderType.APIMART, baseUrl + "/v1", "seedance-2-0",
                "sk-test", AiProxyType.NONE, null, null, null, null);
        when(configService.resolveOwned(7L, 3L, AiModelType.VIDEO)).thenReturn(Optional.of(config));
        when(mediaStorage.normalizeStoredMediaReference(any())).thenAnswer(inv -> inv.getArgument(0));
        when(mediaStorage.isLocalUploadPath(any())).thenReturn(true);
        when(mediaStorage.readVideoInput(any(), anyLong(), eq(false), anyInt())).thenReturn(new byte[]{1, 2, 3, 4});

        GenerationJobRepository jobRepo = mock(GenerationJobRepository.class);
        CreativeRunRepository runRepo = mock(CreativeRunRepository.class);
        when(jobRepo.find("job-apimart-cancel")).thenAnswer(invocation -> Optional.of(GenerationJob.builder()
                .jobId("job-apimart-cancel").runId("run-1").status(GenerationJobStatus.SUBMITTING)
                .ownerInstanceId("worker-1").ownerEpoch(1L).leaseUntil(LocalDateTime.now().plusMinutes(5))
                .cancelRequested(cancelled.get()).build()));
        when(runRepo.findByRunId("run-1")).thenReturn(Optional.of(CreativeRun.builder()
                .runId("run-1").status(CreativeRunStatus.WAITING).build()));

        ApiMartVideoProvider provider = new ApiMartVideoProvider(
                videoConfigs, clients, properties, codec, mediaStorage, new ApiMartMediaUploadClient(clients));
        provider.setCancellationChecker(new GenerationCancellationChecker(jobRepo, runRepo));

        VideoGenerationChange input = videoConfigs.canonicalize(new VideoGenerationChange(
                12L, 3L, "A cultivator stands by a river", 6, "16:9", "seedance-2-0", null,
                VideoGenerationMode.REFERENCE, null, null,
                List.of("/uploads/generated/ref1.png", "/uploads/generated/ref2.png"), null, null), 7L);
        GenerationJob job = GenerationJob.builder()
                .jobId("job-apimart-cancel").runId("run-1").userId(7L).projectId(5L).shotId(12L)
                .provider(GenerationProviderKey.APIMART).configId(3L)
                .ownerInstanceId("worker-1").ownerEpoch(1L).leaseUntil(LocalDateTime.now().plusMinutes(5))
                .cancelRequested(false)
                .configSnapshotJson(codec.write(GenerationConfigSnapshot.from(config)))
                .requestJson(codec.write(input))
                .status(GenerationJobStatus.SUBMITTING)
                .build();

        GenerationSubmission submission = provider.submit(job);

        assertThat(submission.providerJobId()).isNull();
        assertThat(submission.snapshot().status()).isEqualTo(GenerationJobStatus.CANCELLED);
        assertThat(requestedPaths).containsExactly("POST /v1/uploads/images");
    }

    /** 验证 Vectron MiniMax 在单个参考图上传期间被停止后，不再发起 /v2/video_generation 生成请求。 */
    @Test
    void vectronVideoAbortsAfterLastUploadBeforeSubmittingGeneration() {
        AtomicBoolean cancelled = new AtomicBoolean(false);
        routes.put("/v1/h3/files/upload", exchange -> {
            cancelled.set(true);
            writeJson(exchange, 200, "{\"file\":{\"id\":\"file_123\"}}");
        });
        routes.put("/v2/video_generation", exchange -> writeJson(exchange, 200, "{\"task_id\":\"should_not_run\"}"));

        ResolvedAiProviderConfig config = new ResolvedAiProviderConfig(
                4L, AiProviderType.VECTRON_MINIMAX, baseUrl, "MiniMax-H3",
                "sk-vectron", AiProxyType.NONE, null, null, null, null);
        when(configService.resolveOwned(7L, 4L, AiModelType.VIDEO)).thenReturn(Optional.of(config));
        when(mediaStorage.normalizeStoredMediaReference(any())).thenAnswer(inv -> inv.getArgument(0));
        when(mediaStorage.isLocalUploadPath(any())).thenReturn(true);
        when(mediaStorage.readVideoInput(any(), anyLong(), eq(false), anyInt())).thenReturn(new byte[]{1, 2, 3, 4});

        GenerationJobRepository jobRepo = mock(GenerationJobRepository.class);
        CreativeRunRepository runRepo = mock(CreativeRunRepository.class);
        when(jobRepo.find("job-vectron-cancel")).thenAnswer(invocation -> Optional.of(GenerationJob.builder()
                .jobId("job-vectron-cancel").runId("run-2").status(GenerationJobStatus.SUBMITTING)
                .ownerInstanceId("worker-1").ownerEpoch(2L).leaseUntil(LocalDateTime.now().plusMinutes(5))
                .cancelRequested(cancelled.get()).build()));
        when(runRepo.findByRunId("run-2")).thenReturn(Optional.of(CreativeRun.builder()
                .runId("run-2").status(CreativeRunStatus.WAITING).build()));

        VectronMiniMaxVideoProvider provider = new VectronMiniMaxVideoProvider(
                videoConfigs, clients, properties, codec, mediaStorage);
        provider.setCancellationChecker(new GenerationCancellationChecker(jobRepo, runRepo));

        VideoGenerationChange input = videoConfigs.canonicalize(new VideoGenerationChange(
                12L, 4L, "River mist rises", 6, "16:9", "MiniMax-H3", null,
                VideoGenerationMode.KEYFRAME, "/uploads/generated/first.png", null, null, null, null), 7L);
        GenerationJob job = GenerationJob.builder()
                .jobId("job-vectron-cancel").runId("run-2").userId(7L).projectId(5L).shotId(12L)
                .provider(GenerationProviderKey.VECTRON_MINIMAX).configId(4L)
                .ownerInstanceId("worker-1").ownerEpoch(2L).leaseUntil(LocalDateTime.now().plusMinutes(5))
                .cancelRequested(false)
                .configSnapshotJson(codec.write(GenerationConfigSnapshot.from(config)))
                .requestJson(codec.write(input))
                .status(GenerationJobStatus.SUBMITTING)
                .build();

        GenerationSubmission submission = provider.submit(job);

        assertThat(submission.providerJobId()).isNull();
        assertThat(submission.snapshot().status()).isEqualTo(GenerationJobStatus.CANCELLED);
        assertThat(requestedPaths).containsExactly("POST /v1/h3/files/upload");
    }

    /** 验证取消探测器能识别取消标志、租约代次漂移、实例归属变化、租约过期以及所属 Run 取消。 */
    @Test
    void cancellationCheckerDetectsJobCancelEpochDriftAndRunCancellation() {
        GenerationJobRepository jobRepo = mock(GenerationJobRepository.class);
        CreativeRunRepository runRepo = mock(CreativeRunRepository.class);
        GenerationCancellationChecker checker = new GenerationCancellationChecker(jobRepo, runRepo);

        LocalDateTime validLease = LocalDateTime.now().plusMinutes(5);
        GenerationJob claimed = GenerationJob.builder()
                .jobId("job-probe").runId("run-probe").ownerInstanceId("worker-1").ownerEpoch(3L)
                .leaseUntil(validLease).cancelRequested(false).build();

        // 1. 作业、租约与 Run 均正常
        when(jobRepo.find("job-probe")).thenReturn(Optional.of(GenerationJob.builder()
                .jobId("job-probe").runId("run-probe").status(GenerationJobStatus.SUBMITTING)
                .ownerInstanceId("worker-1").ownerEpoch(3L).leaseUntil(validLease).cancelRequested(false).build()));
        when(runRepo.findByRunId("run-probe")).thenReturn(Optional.of(CreativeRun.builder()
                .runId("run-probe").status(CreativeRunStatus.WAITING).build()));
        assertThat(checker.isCancellationRequested(claimed)).isFalse();

        // 2. Run 被取消
        when(runRepo.findByRunId("run-probe")).thenReturn(Optional.of(CreativeRun.builder()
                .runId("run-probe").status(CreativeRunStatus.CANCEL_REQUESTED).build()));
        assertThat(checker.isCancellationRequested(claimed)).isTrue();

        // 3. ownerEpoch 已漂移
        when(runRepo.findByRunId("run-probe")).thenReturn(Optional.of(CreativeRun.builder()
                .runId("run-probe").status(CreativeRunStatus.WAITING).build()));
        when(jobRepo.find("job-probe")).thenReturn(Optional.of(GenerationJob.builder()
                .jobId("job-probe").runId("run-probe").status(GenerationJobStatus.SUBMITTING)
                .ownerInstanceId("worker-1").ownerEpoch(4L).leaseUntil(validLease).cancelRequested(false).build()));
        assertThat(checker.isCancellationRequested(claimed)).isTrue();

        // 4. 执行实例归属已变更为其他实例
        when(jobRepo.find("job-probe")).thenReturn(Optional.of(GenerationJob.builder()
                .jobId("job-probe").runId("run-probe").status(GenerationJobStatus.SUBMITTING)
                .ownerInstanceId("worker-2").ownerEpoch(3L).leaseUntil(validLease).cancelRequested(false).build()));
        assertThat(checker.isCancellationRequested(claimed)).isTrue();

        // 5. leaseUntil 已过期
        when(jobRepo.find("job-probe")).thenReturn(Optional.of(GenerationJob.builder()
                .jobId("job-probe").runId("run-probe").status(GenerationJobStatus.SUBMITTING)
                .ownerInstanceId("worker-1").ownerEpoch(3L).leaseUntil(LocalDateTime.now().minusSeconds(1))
                .cancelRequested(false).build()));
        assertThat(checker.isCancellationRequested(claimed)).isTrue();

        // 6. leaseUntil 为空
        when(jobRepo.find("job-probe")).thenReturn(Optional.of(GenerationJob.builder()
                .jobId("job-probe").runId("run-probe").status(GenerationJobStatus.SUBMITTING)
                .ownerInstanceId("worker-1").ownerEpoch(3L).leaseUntil(null).cancelRequested(false).build()));
        assertThat(checker.isCancellationRequested(claimed)).isTrue();
    }

    /** 输出 JSON 响应到嵌入式 HTTP 桩。 */
    private static void writeJson(HttpExchange exchange, int status, String json) {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        try {
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        } catch (IOException ignored) {
        } finally {
            exchange.close();
        }
    }
}
