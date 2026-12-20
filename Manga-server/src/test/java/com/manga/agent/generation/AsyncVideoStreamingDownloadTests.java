package com.manga.agent.generation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import com.manga.config.properties.AliyunOssProperties;
import com.manga.config.properties.ExternalHttpProperties;
import com.manga.config.properties.MediaUploadProperties;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.entity.GenerationMediaObject;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.repository.GenerationCallbackRepository;
import com.manga.repository.GenerationJobRepository;
import com.manga.service.AiProviderConfigService;
import com.manga.service.MediaStorageService;
import com.manga.service.storage.AliyunOssStorageStrategy;
import com.manga.service.storage.GeneratedMediaFormat;
import com.manga.service.storage.GeneratedMediaReference;
import com.manga.service.storage.LocalStorageStrategy;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.unit.DataSize;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 覆盖大视频 1GB 上限配置绑定、流式落盘校验、超限/伪造容器头早停以及本地存储与 Worker 临时文件清理。 */
class AsyncVideoStreamingDownloadTests {

    private static final int TEST_CHUNK_BYTES = 16 * 1024;
    private static final int TEST_SAMPLE_VIDEO_BYTES = 128 * 1024;
    private static final long TEST_SMALL_VIDEO_LIMIT_BYTES = 32 * 1024L;

    @TempDir
    Path tempDir;

    private HttpServer server;
    private String baseUrl;
    private Map<String, Consumer<HttpExchange>> routes;
    private ValidatorFactory validatorFactory;
    private ChangeSetCodec codec;
    private ExternalHttpClientFactory clients;
    private AiProviderConfigService configService;
    private VideoGenerationConfigService videoConfigs;
    private MediaStorageService mediaStorage;
    private ApiMartMediaUploadClient uploadClient;

    /** 初始化嵌入式 HTTP 服务与测试依赖。 */
    @BeforeEach
    void setUp() throws Exception {
        routes = new ConcurrentHashMap<>();
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", exchange -> {
            Consumer<HttpExchange> handler = routes.get(exchange.getRequestURI().getPath());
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
        uploadClient = new ApiMartMediaUploadClient(clients);
    }

    /** 关闭嵌入式 HTTP 服务与校验器工厂。 */
    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
        if (validatorFactory != null) {
            validatorFactory.close();
        }
    }

    /** 验证 1GB 默认视频上限及自定义属性绑定生效，同时兼容旧版 14 参构造器。 */
    @Test
    void bindsDefaultOneGigabyteVideoLimitAndSupportsCustomOverride() {
        new ApplicationContextRunner()
                .withUserConfiguration(GenerationPropertiesBindingTestConfig.class)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    GenerationProperties props = context.getBean(GenerationProperties.class);
                    assertThat(props.maxMediaBytes()).isEqualTo(GenerationProperties.DEFAULT_MAX_MEDIA_BYTES);
                    assertThat(props.maxVideoBytes()).isEqualTo(GenerationProperties.DEFAULT_MAX_VIDEO_BYTES);
                });

        new ApplicationContextRunner()
                .withUserConfiguration(GenerationPropertiesBindingTestConfig.class)
                .withPropertyValues("manga.creative.generation.max-video-bytes=536870912")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    GenerationProperties props = context.getBean(GenerationProperties.class);
                    assertThat(props.maxVideoBytes()).isEqualTo(536_870_912L);
                });

        GenerationProperties legacy = new GenerationProperties(
                4, 40, 20, 4, 2,
                Duration.ofMinutes(20), Duration.ofSeconds(10), Duration.ofMinutes(5),
                Duration.ofHours(24), Duration.ofSeconds(15), 20_971_520,
                Duration.ofMinutes(5), "", Duration.ofMinutes(5));
        assertThat(legacy.maxVideoBytes()).isEqualTo(GenerationProperties.DEFAULT_MAX_VIDEO_BYTES);
    }

    /** 验证多数据块 MP4 流式下载准确落盘、计算 SHA-256 并允许超过 maxMediaBytes 但小于 maxVideoBytes 的视频。 */
    @Test
    void streamsMultiChunkMp4LargerThanImageCapWithinVideoLimit() throws Exception {
        byte[] sampleMp4 = createSampleMp4(TEST_SAMPLE_VIDEO_BYTES);
        String expectedSha256 = sha256(sampleMp4);
        routes.put("/cdn/big.mp4", exchange -> writeChunked(exchange, 200, "video/mp4", sampleMp4, false));

        // 故意将图片上限设小（16KB），视频上限设大（1GB），验证视频走独立 maxVideoBytes 而非 maxMediaBytes。
        GenerationProperties props = createProperties(16 * 1024, GenerationProperties.DEFAULT_MAX_VIDEO_BYTES);
        ApiMartVideoProvider provider = new ApiMartVideoProvider(
                videoConfigs, clients, props, codec, mediaStorage, uploadClient);
        GenerationJob job = createMaterializingJob(baseUrl + "/cdn/big.mp4");

        DownloadedMediaFile downloaded = provider.downloadToFile(job);
        try {
            assertThat(provider.supportsStreamingDownload()).isTrue();
            assertThat(downloaded.byteSize()).isEqualTo(sampleMp4.length);
            assertThat(downloaded.sha256()).isEqualTo(expectedSha256);
            assertThat(Files.readAllBytes(downloaded.path())).isEqualTo(sampleMp4);
        } finally {
            Files.deleteIfExists(downloaded.path());
        }
    }

    /** 验证响应头 Content-Length 超过视频上限时立即按 PROTOCOL 拒绝，不执行无意义下载。 */
    @Test
    void rejectsOversizedVideoByContentLengthImmediately() {
        byte[] oversizedMp4 = createSampleMp4(TEST_SAMPLE_VIDEO_BYTES);
        routes.put("/cdn/too-large-header.mp4", exchange -> writeChunked(exchange, 200, "video/mp4", oversizedMp4, true));

        GenerationProperties props = createProperties(16 * 1024, TEST_SMALL_VIDEO_LIMIT_BYTES);
        ApiMartVideoProvider provider = new ApiMartVideoProvider(
                videoConfigs, clients, props, codec, mediaStorage, uploadClient);
        GenerationJob job = createMaterializingJob(baseUrl + "/cdn/too-large-header.mp4");

        assertThatThrownBy(() -> provider.downloadToFile(job))
                .isInstanceOfSatisfying(GenerationException.class, exception -> {
                    assertThat(exception.error()).isEqualTo(GenerationError.PROTOCOL);
                    assertThat(exception.displayMessage()).contains("超过平台大小上限");
                });
    }

    /** 验证无 Content-Length 的分块视频超过上限时在流式接收阶段中止并归类为 PROTOCOL。 */
    @Test
    void abortsChunkedStreamWhenRunningBytesExceedVideoLimit() {
        byte[] oversizedMp4 = createSampleMp4(TEST_SAMPLE_VIDEO_BYTES);
        routes.put("/cdn/too-large-chunked.mp4", exchange -> writeChunked(exchange, 200, "video/mp4", oversizedMp4, false));

        GenerationProperties props = createProperties(16 * 1024, TEST_SMALL_VIDEO_LIMIT_BYTES);
        ApiMartVideoProvider provider = new ApiMartVideoProvider(
                videoConfigs, clients, props, codec, mediaStorage, uploadClient);
        GenerationJob job = createMaterializingJob(baseUrl + "/cdn/too-large-chunked.mp4");

        assertThatThrownBy(() -> provider.downloadToFile(job))
                .isInstanceOfSatisfying(GenerationException.class, exception -> {
                    assertThat(exception.error()).isEqualTo(GenerationError.PROTOCOL);
                    assertThat(exception.displayMessage()).contains("超过平台大小上限");
                });
    }

    /** 验证伪装成 HTTP 200 的非 MP4 内容在读取前 16 字节后即触发 PROTOCOL 拒绝。 */
    @Test
    void rejectsNonMp4PayloadAtHeaderValidation() {
        byte[] fakeHtml = "<html><body>not a real mp4 file at all</body></html>".getBytes(StandardCharsets.UTF_8);
        routes.put("/cdn/fake.mp4", exchange -> writeChunked(exchange, 200, "text/html", fakeHtml, true));

        GenerationProperties props = createProperties(16 * 1024, GenerationProperties.DEFAULT_MAX_VIDEO_BYTES);
        ApiMartVideoProvider provider = new ApiMartVideoProvider(
                videoConfigs, clients, props, codec, mediaStorage, uploadClient);
        GenerationJob job = createMaterializingJob(baseUrl + "/cdn/fake.mp4");

        assertThatThrownBy(() -> provider.downloadToFile(job))
                .isInstanceOfSatisfying(GenerationException.class, exception -> {
                    assertThat(exception.error()).isEqualTo(GenerationError.PROTOCOL);
                    assertThat(exception.displayMessage()).contains("MP4");
                });
    }

    /** 验证本地存储流式落盘与 Worker 转存流程原子落盘并始终清理下载临时文件。 */
    @Test
    void persistsStreamedVideoViaLocalStorageAndCleansUpTempFile() throws Exception {
        byte[] sampleMp4 = createSampleMp4(TEST_SAMPLE_VIDEO_BYTES);
        String expectedSha256 = sha256(sampleMp4);
        Path downloadedTemp = Files.createTempFile("worker-stream-test-", ".part");
        Files.write(downloadedTemp, sampleMp4);

        var uploadProps = new MediaUploadProperties(tempDir, "/uploads", DataSize.ofMegabytes(8), DataSize.ofMegabytes(15));
        var ossProps = new AliyunOssProperties(false, "", "", "", "", "manga", "");
        var local = new LocalStorageStrategy(uploadProps);
        var oss = new AliyunOssStorageStrategy(ossProps);
        var realStorage = new MediaStorageService(ossProps, oss, local, List.of(local, oss));
        ReflectionTestUtils.invokeMethod(realStorage, "initializeStrategyMap");

        String jobId = UUID.randomUUID().toString();
        GenerationJob job = GenerationJob.builder()
                .jobId(jobId).runId("run-1").stepId("step-1")
                .userId(7L).projectId(5L).shotId(27L)
                .provider(GenerationProviderKey.APIMART)
                .status(GenerationJobStatus.MATERIALIZING)
                .ownerEpoch(1L).resultUrl("https://cdn.example.com/out.mp4")
                .build();

        GenerationJobService lifecycle = mock(GenerationJobService.class);
        GenerationJobRepository jobRepository = mock(GenerationJobRepository.class);
        GenerationProviderRegistry registry = mock(GenerationProviderRegistry.class);
        GenerationProvider provider = mock(GenerationProvider.class);

        when(lifecycle.claim(jobId)).thenReturn(job);
        when(registry.require(job)).thenReturn(provider);
        when(provider.supportsStreamingDownload()).thenReturn(true);
        when(provider.format()).thenReturn(GeneratedMediaFormat.MP4);
        when(provider.downloadToFile(job))
                .thenReturn(new DownloadedMediaFile(downloadedTemp, sampleMp4.length, expectedSha256));
        when(lifecycle.prepareMedia(eq(job), any(GeneratedMediaReference.class))).thenAnswer(invocation -> {
            GeneratedMediaReference ref = invocation.getArgument(1);
            return GenerationMediaObject.builder()
                    .id(99L).jobId(jobId).ownerEpoch(1L)
                    .storageType(ref.storageType()).storageNamespace(ref.namespace())
                    .objectName(ref.name()).url(ref.url()).mediaFormat(ref.format())
                    .build();
        });

        GenerationProperties props = createProperties(20_971_520, GenerationProperties.DEFAULT_MAX_VIDEO_BYTES);
        GenerationJobWorker worker = new GenerationJobWorker(
                lifecycle, jobRepository, registry, props, realStorage,
                Runnable::run, mock(GenerationCallbackRepository.class), mock(GenerationCallbackService.class));

        worker.submitted(new GenerationJobSignal(jobId));

        verify(lifecycle).materialized(job, 99L, sampleMp4.length, expectedSha256);
        assertThat(Files.exists(downloadedTemp)).isFalse();
        Path expectedStored = tempDir.resolve("generated").resolve(jobId + "-1.mp4");
        assertThat(Files.readAllBytes(expectedStored)).isEqualTo(sampleMp4);
        assertThat(Files.exists(tempDir.resolve("generated").resolve(jobId + "-1.mp4.part"))).isFalse();
    }

    /** 验证存储写入失败时 Worker 仍会清理临时视频文件并按 STORAGE 退避重试。 */
    @Test
    void cleansUpTempFileWhenStreamingStorageFails() throws Exception {
        byte[] sampleMp4 = createSampleMp4(TEST_SAMPLE_VIDEO_BYTES);
        String expectedSha256 = sha256(sampleMp4);
        Path downloadedTemp = Files.createTempFile("worker-stream-fail-", ".part");
        Files.write(downloadedTemp, sampleMp4);

        String jobId = UUID.randomUUID().toString();
        GenerationJob job = GenerationJob.builder()
                .jobId(jobId).runId("run-2").stepId("step-2")
                .userId(7L).projectId(5L).shotId(27L)
                .provider(GenerationProviderKey.APIMART)
                .status(GenerationJobStatus.MATERIALIZING)
                .ownerEpoch(1L).resultUrl("https://cdn.example.com/out.mp4")
                .build();

        GenerationJobService lifecycle = mock(GenerationJobService.class);
        GenerationJobRepository jobRepository = mock(GenerationJobRepository.class);
        GenerationProviderRegistry registry = mock(GenerationProviderRegistry.class);
        GenerationProvider provider = mock(GenerationProvider.class);
        MediaStorageService failingStorage = mock(MediaStorageService.class);
        GeneratedMediaReference ref = new GeneratedMediaReference(
                "local", "ns", jobId + "-1", "/uploads/generated/" + jobId + "-1.mp4", GeneratedMediaFormat.MP4);

        when(lifecycle.claim(jobId)).thenReturn(job);
        when(registry.require(job)).thenReturn(provider);
        when(provider.supportsStreamingDownload()).thenReturn(true);
        when(provider.format()).thenReturn(GeneratedMediaFormat.MP4);
        when(provider.downloadToFile(job))
                .thenReturn(new DownloadedMediaFile(downloadedTemp, sampleMp4.length, expectedSha256));
        when(failingStorage.prepareGenerated(jobId, 1L, GeneratedMediaFormat.MP4)).thenReturn(ref);
        when(lifecycle.prepareMedia(job, ref)).thenReturn(GenerationMediaObject.builder().id(100L).build());
        org.mockito.Mockito.doThrow(new IllegalStateException("disk full"))
                .when(failingStorage).storeGeneratedFile(downloadedTemp, sampleMp4.length, ref);

        GenerationProperties props = createProperties(20_971_520, GenerationProperties.DEFAULT_MAX_VIDEO_BYTES);
        GenerationJobWorker worker = new GenerationJobWorker(
                lifecycle, jobRepository, registry, props, failingStorage,
                Runnable::run, mock(GenerationCallbackRepository.class), mock(GenerationCallbackService.class));

        worker.submitted(new GenerationJobSignal(jobId));

        assertThat(Files.exists(downloadedTemp)).isFalse();
        verify(lifecycle).failed(job, GenerationError.STORAGE, GenerationError.STORAGE.message());
    }

    /** 构造用于测试的 GenerationProperties。 */
    private GenerationProperties createProperties(int maxMediaBytes, long maxVideoBytes) {
        return new GenerationProperties(
                4, 40, 20, 4, 2,
                Duration.ofMinutes(20), Duration.ofSeconds(10), Duration.ofMinutes(5),
                Duration.ofHours(24), Duration.ofSeconds(15),
                maxMediaBytes, maxVideoBytes,
                Duration.ofSeconds(15), "", Duration.ofMinutes(5));
    }

    /** 构造指向本地测试网关的视频转存作业并注册配置解析桩。 */
    private GenerationJob createMaterializingJob(String resultUrl) {
        ResolvedAiProviderConfig resolved = new ResolvedAiProviderConfig(
                3L, AiProviderType.APIMART, baseUrl + "/v1", "seedance-2-0",
                "sk-test-apimart", AiProxyType.NONE, null, null, null, null);
        when(configService.resolveOwned(7L, 3L, AiModelType.VIDEO)).thenReturn(Optional.of(resolved));
        return GenerationJob.builder()
                .jobId("job-stream-" + UUID.randomUUID())
                .userId(7L).projectId(5L).shotId(27L)
                .provider(GenerationProviderKey.APIMART)
                .configId(3L)
                .configSnapshotJson(codec.write(GenerationConfigSnapshot.from(resolved)))
                .status(GenerationJobStatus.MATERIALIZING)
                .resultUrl(resultUrl)
                .build();
    }

    /** 生成包含合法 MP4 ftyp 容器头的测试字节负载。 */
    private static byte[] createSampleMp4(int totalBytes) {
        byte[] payload = new byte[totalBytes];
        byte[] header = new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 2, 0};
        System.arraycopy(header, 0, payload, 0, header.length);
        for (int index = header.length; index < totalBytes; index++) {
            payload[index] = (byte) (index * 31 + 7);
        }
        return payload;
    }

    /** 计算字节数组的十六进制 SHA-256 摘要。 */
    private static String sha256(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    /** 分块输出 HTTP 响应体，可选是否携带 Content-Length 响应头。 */
    private static void writeChunked(HttpExchange exchange, int status, String contentType,
            byte[] payload, boolean sendContentLength) {
        try {
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(status, sendContentLength ? payload.length : 0L);
            try (OutputStream out = exchange.getResponseBody()) {
                for (int offset = 0; offset < payload.length; offset += TEST_CHUNK_BYTES) {
                    int length = Math.min(TEST_CHUNK_BYTES, payload.length - offset);
                    out.write(payload, offset, length);
                    out.flush();
                }
            }
        } catch (IOException ignored) {
            // 客户端主动早停中止下载时服务端写入可能抛出连接断开异常，属于预期行为。
        } finally {
            exchange.close();
        }
    }
}
