package com.manga.agent.generation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.blueprint.ModelSnapshot;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.model.OpenAiCompatibleChatModelProvider;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import com.manga.config.properties.ExternalHttpProperties;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.AiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.entity.GenerationMediaObject;
import com.manga.integration.ai.AiProviderHttpClient;
import com.manga.integration.ai.ApiMartEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.repository.AiProviderConfigRepository;
import com.manga.service.AiProviderConfigService;
import com.manga.service.MediaStorageService;
import com.manga.service.ProjectAssetService;
import com.manga.service.storage.GeneratedMediaFormat;
import com.manga.service.storage.GeneratedMediaReference;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.model.ToolSchema;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 端到端验证 APIMart 文本对话、分类模型目录、异步图片（含多参考图上传）及异步视频（含首尾帧与参考音频）适配。 */
class ApiMartProviderTests {

    /** 测试模拟服务统一上下文前缀，验证自定义反向代理路径不被剥离。 */
    private static final String PREFIX = "/proxy";

    private final ObjectMapper mapper = new ObjectMapper();
    private final ChangeSetCodec codec = new ChangeSetCodec(
            mapper, Validation.buildDefaultValidatorFactory().getValidator());
    private final ExternalHttpClientFactory clients = new ExternalHttpClientFactory(
            new ExternalHttpProperties(Duration.ofSeconds(3), Duration.ofSeconds(5)));
    private final Map<String, Consumer<HttpExchange>> routes = new ConcurrentHashMap<>();
    private final List<String> requestLog = new ArrayList<>();
    private final List<JsonNode> jsonBodies = new ArrayList<>();
    private final List<String> authHeaders = new ArrayList<>();

    private HttpServer server;
    private String baseUrl;
    private AiProviderConfigService configService;
    private AiProviderConfigRepository configRepository;
    private MediaStorageService mediaStorage;
    private ProjectAssetService projectAssets;
    private GenerationProperties generationProperties;
    private ApiMartMediaUploadClient uploadClient;
    private ImageGenerationConfigService imageConfigs;
    private VideoGenerationConfigService videoConfigs;

    /** 启动本地模拟 HTTP 网关并装配 APIMart 所需全部依赖。 */
    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(PREFIX, this::handleExchange);
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort() + PREFIX;

        configService = mock(AiProviderConfigService.class);
        configRepository = mock(AiProviderConfigRepository.class);
        mediaStorage = mock(MediaStorageService.class);
        projectAssets = mock(ProjectAssetService.class);
        generationProperties = new GenerationProperties(
                8, 40, 20, 8, 6,
                Duration.ofMinutes(20), Duration.ofSeconds(10),
                Duration.ofMinutes(5), Duration.ofHours(24),
                Duration.ofSeconds(15), 20971520, Duration.ofMinutes(5),
                "", Duration.ofMinutes(5));
        uploadClient = new ApiMartMediaUploadClient(clients);
        imageConfigs = new ImageGenerationConfigService(configService, configRepository);
        videoConfigs = new VideoGenerationConfigService(configRepository, configService, mediaStorage);
    }

    /** 关闭模拟 HTTP 网关释放端口资源。 */
    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    /** 验证 APIMart 地址校验与 /v1 路径规范化（保留自定义反向代理前缀）。 */
    @Test
    void endpointNormalizesRootAndVersionedUrls() {
        assertThat(ApiMartEndpoint.supports("https://api.apimart.ai")).isTrue();
        assertThat(ApiMartEndpoint.supports("https://api.apimart.ai/v1/")).isTrue();
        assertThat(ApiMartEndpoint.supports("https://user:pass@api.apimart.ai")).isFalse();
        assertThat(ApiMartEndpoint.rootBaseUrl("https://api.apimart.ai/v1/")).isEqualTo("https://api.apimart.ai");
        assertThat(ApiMartEndpoint.rootBaseUrl(baseUrl + "/v1")).isEqualTo(baseUrl);
        assertThat(ApiMartEndpoint.versionedBaseUrl(baseUrl)).isEqualTo(baseUrl + "/v1");
    }

    /** 验证 APIMart 文本对话通过 OpenAI 兼容协议流式返回内容并携带原生工具定义。 */
    @Test
    void textChatStreamsOverOpenAiCompatibleV1Endpoint() {
        respond("/v1/chat/completions", 200, "text/event-stream", """
                data: {"id":"cmpl-1","model":"gpt-5","choices":[{"index":0,"delta":{"role":"assistant","content":"已接入APIMart"},"finish_reason":"stop"}]}

                data: [DONE]

                """);
        OpenAiCompatibleChatModelProvider chatProvider = new OpenAiCompatibleChatModelProvider();
        assertThat(chatProvider.supportedTypes()).contains(AiProviderType.APIMART);
        AiProviderConfig saved = AiProviderConfig.builder().providerType(AiProviderType.APIMART).build();
        ModelSnapshot snapshot = new ModelSnapshot(10L, AiProviderType.APIMART, baseUrl, "gpt-5", "fp", 32768);
        try (var model = chatProvider.create(saved, snapshot, "apimart-key", null)) {
            Msg user = Msg.builderForRole(MsgRole.USER).name("user").textContent("hello").build();
            ToolSchema tool = ToolSchema.builder().name("read_project").description("Read")
                    .parameters(Map.of("type", "object", "properties", Map.of())).build();
            var chunks = model.model().stream(List.of(user), List.of(tool), null)
                    .collectList().block(Duration.ofSeconds(8));
            assertThat(chunks).isNotEmpty();
        }
        assertThat(requestLog).containsExactly("POST " + PREFIX + "/v1/chat/completions");
        assertThat(authHeaders).containsExactly("Bearer apimart-key");
        assertThat(jsonBodies.getFirst().path("model").asText()).isEqualTo("gpt-5");
        assertThat(jsonBodies.getFirst().at("/tools/0/function/name").asText()).isEqualTo("read_project");
    }

    /** 验证 APIMart 拉取模型目录按能力自动附加 expand=category 与 category 过滤。 */
    @Test
    void modelCatalogFiltersByCategoryForApiMart() {
        respond("/v1/models?expand=category&category=video", 200, "application/json", """
                {"data":[{"id":"seedance-2-0","category":"video"},{"id":"viduq4-preview","category":"video"}]}
                """);
        AiProviderHttpClient httpClient = new AiProviderHttpClient(clients);
        var options = httpClient.listModels(
                AiProviderType.APIMART, AiModelType.VIDEO, URI.create(baseUrl), "apimart-key", null);
        assertThat(options).extracting("id").containsExactly("seedance-2-0", "viduq4-preview");
        assertThat(requestLog).containsExactly("GET " + PREFIX + "/v1/models?expand=category&category=video");
    }

    /** 验证 APIMart 异步生图支持多参考图上传去重、任务轮询及 JPEG 成图转码为 PNG。 */
    @Test
    void asyncImageUploadsReferencesPollsTaskAndTranscodesJpegToPng() throws Exception {
        byte[] samplePng = createImageBytes("png");
        byte[] sampleJpeg = createImageBytes("jpeg");
        AtomicInteger uploadCounter = new AtomicInteger();

        routes.put("/v1/uploads/images?retention_days=3", exchange -> {
            int seq = uploadCounter.incrementAndGet();
            writeJson(exchange, 200, "{\"url\":\"" + baseUrl + "/cdn/ref-" + seq + ".png\"}");
        });
        respond("/v1/images/generations", 200, "application/json", """
                {"code":200,"data":[{"status":"submitted","task_id":"task_img_001"}]}
                """);
        respond("/v1/tasks/task_img_001?language=zh", 200, "application/json", """
                {"code":200,"data":{"id":"task_img_001","status":"completed","progress":100,"result":{"images":[{"url":["%s/cdn/out.jpg"]}]}}}
                """.formatted(baseUrl));
        routes.put("/cdn/out.jpg", exchange -> writeBytes(exchange, 200, "image/jpeg", sampleJpeg));

        ResolvedAiProviderConfig resolved = resolvedConfig(AiModelType.IMAGE, "gpt-image-2-official");
        when(configService.resolveOwned(7L, 3L, AiModelType.IMAGE)).thenReturn(Optional.of(resolved));
        GenerationMediaObject ref1 = GenerationMediaObject.builder()
                .id(1L).storageType("LOCAL").storageNamespace("generated").objectName("hero-front")
                .mediaFormat(GeneratedMediaFormat.PNG).url("/uploads/generated/hero-front.png").build();
        GenerationMediaObject ref2 = GenerationMediaObject.builder()
                .id(2L).storageType("LOCAL").storageNamespace("generated").objectName("style-anchor")
                .mediaFormat(GeneratedMediaFormat.PNG).url("/uploads/generated/style-anchor.png").build();
        when(projectAssets.currentReferenceMedia(5L, 88L)).thenReturn(List.of(ref1, ref2, ref1));
        when(mediaStorage.readGeneratedBytes(any(GeneratedMediaReference.class), anyInt())).thenReturn(samplePng);

        ImageGenerationChange input = imageConfigs.canonicalize(
                new ImageGenerationChange(null, GenerationProviderKey.APIMART, 3L, "gpt-image-2-official",
                        "Ancient bronze mirror in moonlit creek", 1920, 1080, null),
                7L);
        GenerationJob job = GenerationJob.builder()
                .jobId("job-img-1").userId(7L).projectId(5L).targetVisualId(88L)
                .provider(GenerationProviderKey.APIMART).configId(3L)
                .configSnapshotJson(codec.write(GenerationConfigSnapshot.from(resolved)))
                .requestJson(codec.write(input))
                .status(GenerationJobStatus.SUBMITTING)
                .build();

        ApiMartImageProvider imageProvider = new ApiMartImageProvider(
                imageConfigs, clients, generationProperties, codec, projectAssets, mediaStorage, uploadClient, null, null);

        GenerationSubmission submitted = imageProvider.submit(job);
        assertThat(submitted.providerJobId()).isEqualTo("task_img_001");
        assertThat(submitted.snapshot().status()).isEqualTo(GenerationJobStatus.SUBMITTED);
        assertThat(uploadCounter.get()).isEqualTo(2);

        JsonNode submitBody = jsonBodies.getLast();
        assertThat(submitBody.path("model").asText()).isEqualTo("gpt-image-2-official");
        assertThat(submitBody.path("size").asText()).isEqualTo("16:9");
        assertThat(submitBody.path("resolution").asText()).isEqualTo("2k");
        assertThat(submitBody.path("image_urls")).hasSize(3);
        assertThat(submitBody.at("/image_urls/0").asText()).isEqualTo(baseUrl + "/cdn/ref-1.png");
        assertThat(submitBody.at("/image_urls/2").asText()).isEqualTo(baseUrl + "/cdn/ref-1.png");

        job.setProviderJobId(submitted.providerJobId());
        job.setStatus(GenerationJobStatus.SUBMITTED);
        GenerationSnapshot polled = imageProvider.query(job);
        assertThat(polled.status()).isEqualTo(GenerationJobStatus.MATERIALIZING);
        assertThat(polled.progress()).isEqualTo(100);
        assertThat(polled.resultUrl()).isEqualTo(baseUrl + "/cdn/out.jpg");

        job.setResultUrl(polled.resultUrl());
        byte[] normalizedPng = imageProvider.download(job);
        assertThat(GeneratedImageValidator.validatePng(normalizedPng, generationProperties.maxMediaBytes()))
                .isNotEmpty();
    }

    /** 验证 APIMart 异步视频支持本地参考图与音频自动上传、多角色参数构造及 MP4 成片下载。 */
    @Test
    void asyncVideoUploadsLocalReferencesPollsTaskAndDownloadsMp4() throws Exception {
        byte[] samplePng = createImageBytes("png");
        byte[] sampleAudio = "ID3-fake-mp3-payload".getBytes(StandardCharsets.UTF_8);
        byte[] sampleMp4 = new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 2, 0, 0, 0, 0, 0};

        respond("/v1/uploads/images?retention_days=3", 200, "application/json",
                "{\"url\":\"" + baseUrl + "/cdn/char-ref.png\"}");
        respond("/v1/uploads/audios?retention_days=3", 200, "application/json",
                "{\"url\":\"" + baseUrl + "/cdn/voice-ref.mp3\"}");
        respond("/v1/videos/generations", 200, "application/json", """
                {"code":200,"data":[{"status":"submitted","task_id":"task_vid_001"}]}
                """);
        respond("/v1/tasks/task_vid_001?language=zh", 200, "application/json", """
                {"code":200,"data":{"id":"task_vid_001","status":"completed","progress":100,"result":{"videos":[{"url":["%s/cdn/shot.mp4"]}]}}}
                """.formatted(baseUrl));
        routes.put("/cdn/shot.mp4", exchange -> writeBytes(exchange, 200, "video/mp4", sampleMp4));

        ResolvedAiProviderConfig resolved = resolvedConfig(AiModelType.VIDEO, "seedance-2-0");
        when(configService.resolveOwned(7L, 3L, AiModelType.VIDEO)).thenReturn(Optional.of(resolved));
        when(mediaStorage.normalizeStoredMediaReference(any())).thenAnswer(inv -> inv.getArgument(0));
        when(mediaStorage.isLocalUploadPath("/uploads/generated/hero.png")).thenReturn(true);
        when(mediaStorage.isLocalUploadPath("/uploads/audio/voice.mp3")).thenReturn(true);
        when(mediaStorage.readVideoInput(eq("/uploads/generated/hero.png"), anyLong(), eq(false), anyInt()))
                .thenReturn(samplePng);
        when(mediaStorage.readVideoInput(eq("/uploads/audio/voice.mp3"), anyLong(), eq(true), anyInt()))
                .thenReturn(sampleAudio);

        VideoGenerationChange input = videoConfigs.canonicalize(
                new VideoGenerationChange(
                        12L, 3L, "A young cultivator gazes into a bronze mirror", 6, "16:9",
                        "seedance-2-0", null, VideoGenerationMode.REFERENCE,
                        null, null,
                        List.of("/uploads/generated/hero.png"),
                        List.of("/uploads/audio/voice.mp3"),
                        new VideoOutputSettings("720P", true, 42, null)),
                7L);
        GenerationJob job = GenerationJob.builder()
                .jobId("job-vid-1").userId(7L).projectId(5L).shotId(12L)
                .provider(GenerationProviderKey.APIMART).configId(3L)
                .configSnapshotJson(codec.write(GenerationConfigSnapshot.from(resolved)))
                .requestJson(codec.write(input))
                .status(GenerationJobStatus.SUBMITTING)
                .build();

        ApiMartVideoProvider videoProvider = new ApiMartVideoProvider(
                videoConfigs, clients, generationProperties, codec, mediaStorage, uploadClient);

        GenerationSubmission submitted = videoProvider.submit(job);
        assertThat(submitted.providerJobId()).isEqualTo("task_vid_001");
        assertThat(submitted.snapshot().status()).isEqualTo(GenerationJobStatus.SUBMITTED);

        JsonNode submitBody = jsonBodies.getLast();
        assertThat(submitBody.path("model").asText()).isEqualTo("seedance-2-0");
        assertThat(submitBody.path("size").asText()).isEqualTo("16:9");
        assertThat(submitBody.path("resolution").asText()).isEqualTo("720p");
        assertThat(submitBody.path("duration").asInt()).isEqualTo(6);
        assertThat(submitBody.path("seed").asInt()).isEqualTo(42);
        assertThat(submitBody.path("generate_audio").asBoolean()).isTrue();
        assertThat(submitBody.at("/image_with_roles/0/url").asText()).isEqualTo(baseUrl + "/cdn/char-ref.png");
        assertThat(submitBody.at("/image_with_roles/0/role").asText()).isEqualTo("reference_image");
        assertThat(submitBody.at("/audio_urls/0").asText()).isEqualTo(baseUrl + "/cdn/voice-ref.mp3");

        job.setProviderJobId(submitted.providerJobId());
        job.setStatus(GenerationJobStatus.SUBMITTED);
        GenerationSnapshot polled = videoProvider.query(job);
        assertThat(polled.status()).isEqualTo(GenerationJobStatus.MATERIALIZING);
        assertThat(polled.resultUrl()).isEqualTo(baseUrl + "/cdn/shot.mp4");

        job.setResultUrl(polled.resultUrl());
        assertThat(videoProvider.download(job)).isEqualTo(sampleMp4);
    }

    /** 验证不同视频模型家族的首尾帧与音频字段映射符合 APIMart 官方文档。 */
    @Test
    void videoPayloadBuilderAdaptsKeyframesAndAudioAcrossModelFamilies() {
        VideoGenerationChange wanInput = new VideoGenerationChange(
                1L, 3L, "prompt", 5, "16:9", "wan3.0-video", null, VideoGenerationMode.KEYFRAME,
                "https://cdn.example/first.png", "https://cdn.example/last.png",
                null, null, new VideoOutputSettings("1080P", false, null, null));
        Map<String, Object> wanBody = ApiMartVideoPayloadBuilder.build(
                wanInput, "prompt", "https://cdn.example/first.png", "https://cdn.example/last.png", List.of(), List.of());
        assertThat(wanBody).containsEntry("aspect_ratio", "16:9")
                .containsEntry("resolution", "1080P")
                .containsEntry("audio", false)
                .containsKey("image_with_roles");

        VideoGenerationChange veoInput = new VideoGenerationChange(
                1L, 3L, "prompt", 8, "16:9", "veo3.1-lite", null, VideoGenerationMode.KEYFRAME,
                "https://cdn.example/first.png", null, null, null, new VideoOutputSettings("720P", true, null, null));
        Map<String, Object> veoBody = ApiMartVideoPayloadBuilder.build(
                veoInput, "prompt", "https://cdn.example/first.png", null, List.of(), List.of());
        assertThat(veoBody).containsEntry("aspect_ratio", "16:9")
                .containsEntry("resolution", "720p")
                .doesNotContainKey("generate_audio")
                .containsEntry("image_urls", List.of("https://cdn.example/first.png"));
    }

    /** 验证图片配置选项开放 APIMart 多种常用比例并启用参考图能力。 */
    @Test
    void imageOptionsExposeApiMartRatiosAndReferenceCapability() {
        when(configRepository.findAllOwnedBy(7L)).thenReturn(List.of(
                AiProviderConfig.builder()
                        .id(3L).name("APIMart 生图").providerType(AiProviderType.APIMART)
                        .modelType(AiModelType.IMAGE).baseUrl(baseUrl)
                        .defaultModel("seedream-5-0-pro").enabled(true).apiKeyCiphertext("enc")
                        .build()));
        var options = imageConfigs.options(7L);
        var apiMartOption = options.stream()
                .filter(option -> option.provider() == GenerationProviderKey.APIMART)
                .findFirst()
                .orElseThrow();
        assertThat(apiMartOption.supportsReferences()).isTrue();
        assertThat(apiMartOption.sizes()).contains("1024x1024", "1920x1080", "1080x1920", "1440x1080", "1080x1440");
    }

    /** 构造 APIMart 已解析的运行时供应商配置夹具。 */
    private ResolvedAiProviderConfig resolvedConfig(AiModelType modelType, String model) {
        return new ResolvedAiProviderConfig(
                3L, AiProviderType.APIMART, baseUrl, model, "apimart-key",
                AiProxyType.NONE, null, null, null, null);
    }

    /** 注册返回固定状态与正文的模拟路由。 */
    private void respond(String relativePathAndQuery, int status, String contentType, String body) {
        routes.put(relativePathAndQuery, exchange -> writeBytes(
                exchange, status, contentType, body.getBytes(StandardCharsets.UTF_8)));
    }

    /** 处理模拟 HTTP 服务收到的请求并记录路径、鉴权头与 JSON 请求体。 */
    private void handleExchange(HttpExchange exchange) throws IOException {
        URI uri = exchange.getRequestURI();
        String fullPath = uri.getRawQuery() == null ? uri.getRawPath() : uri.getRawPath() + "?" + uri.getRawQuery();
        String relative = fullPath.startsWith(PREFIX) ? fullPath.substring(PREFIX.length()) : fullPath;
        requestLog.add(exchange.getRequestMethod() + " " + fullPath);
        String authHeader = exchange.getRequestHeaders().getFirst("Authorization");
        if (authHeader != null) {
            authHeaders.add(authHeader);
        }
        byte[] reqBytes = exchange.getRequestBody().readAllBytes();
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType != null && contentType.contains("application/json") && reqBytes.length > 0) {
            jsonBodies.add(mapper.readTree(reqBytes));
        }
        Consumer<HttpExchange> handler = routes.get(relative);
        if (handler == null) {
            writeBytes(exchange, 404, "application/json", ("{\"error\":\"unmatched " + relative + "\"}").getBytes(StandardCharsets.UTF_8));
            return;
        }
        handler.accept(exchange);
    }

    /** 写入 JSON 响应。 */
    private void writeJson(HttpExchange exchange, int status, String json) {
        writeBytes(exchange, status, "application/json", json.getBytes(StandardCharsets.UTF_8));
    }

    /** 写入原始字节响应。 */
    private void writeBytes(HttpExchange exchange, int status, String contentType, byte[] data) {
        try {
            exchange.getResponseHeaders().set("Content-Type", contentType);
            exchange.sendResponseHeaders(status, data.length);
            exchange.getResponseBody().write(data);
        } catch (IOException exception) {
            throw new IllegalStateException(exception);
        } finally {
            exchange.close();
        }
    }

    /** 生成合法的小尺寸 PNG 或 JPEG 测试图片字节。 */
    private byte[] createImageBytes(String format) throws IOException {
        BufferedImage image = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 8; x++) {
            for (int y = 0; y < 8; y++) {
                image.setRGB(x, y, Color.CYAN.getRGB());
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }
}
