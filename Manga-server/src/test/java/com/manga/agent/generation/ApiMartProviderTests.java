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
import com.manga.integration.ai.AiProviderHttpClient;
import com.manga.integration.ai.ApiMartEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.repository.AiProviderConfigRepository;
import com.manga.service.AiProviderConfigService;
import com.manga.service.MediaStorageService;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.model.ToolSchema;
import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 端到端验证 APIMart 文本对话、分类模型目录、异步图片（含多参考图上传）适配。 */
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
    private GenerationProperties generationProperties;
    private ApiMartMediaUploadClient uploadClient;
    private ImageGenerationConfigService imageConfigs;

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
        generationProperties = new GenerationProperties(
                8, 40, 20, 8, 6,
                Duration.ofMinutes(20), Duration.ofSeconds(10),
                Duration.ofMinutes(5), Duration.ofHours(24),
                Duration.ofSeconds(15), 20971520, Duration.ofMinutes(5),
                "", Duration.ofMinutes(5));
        uploadClient = new ApiMartMediaUploadClient(clients);
        imageConfigs = new ImageGenerationConfigService(configService, configRepository);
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
        respond("/v1/models?expand=category&category=image", 200, "application/json", """
                {"data":[{"id":"gpt-image-2-official","category":"image"},{"id":"seedream-5-0-pro","category":"image"}]}
                """);
        AiProviderHttpClient httpClient = new AiProviderHttpClient(clients);
        var options = httpClient.listModels(
                AiProviderType.APIMART, AiModelType.IMAGE, URI.create(baseUrl), "apimart-key", null);
        assertThat(options).extracting("id").containsExactly("gpt-image-2-official", "seedream-5-0-pro");
        assertThat(requestLog).containsExactly("GET " + PREFIX + "/v1/models?expand=category&category=image");
    }

    /** 验证 APIMart 异步生图支持多参考图上传去重、任务轮询及 JPEG 成图转码为 PNG。 */
    @Test
    void asyncImageUploadsReferencesPollsTaskAndTranscodesJpegToPng() throws Exception {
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

        var job = imageJobWithReferences();
        ApiMartImageProvider imageProvider = new ApiMartImageProvider(
                imageConfigs, clients, generationProperties, codec, mediaStorage, uploadClient,
                mock(GenerationCancellationChecker.class));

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

    @Test
    void cancellationDuringReferenceUploadSkipsRemainingUploadsAndGeneration() throws Exception {
        var job = imageJobWithReferences();
        var checker = mock(GenerationCancellationChecker.class);
        var uploads = new AtomicInteger();
        when(checker.isCancellationRequested(job)).thenAnswer(invocation -> uploads.get() > 0);
        routes.put("/v1/uploads/images?retention_days=3", exchange -> {
            uploads.incrementAndGet();
            writeJson(exchange, 200, "{\"url\":\"" + baseUrl + "/cdn/ref.png\"}");
        });
        var provider = new ApiMartImageProvider(imageConfigs, clients, generationProperties, codec,
                mediaStorage, uploadClient, checker);

        assertThat(provider.submit(job).snapshot().status()).isEqualTo(GenerationJobStatus.CANCELLED);
        assertThat(uploads.get()).isOne();
        assertThat(requestLog).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void connectionRefusalFailsSubmitButOnlyDefersQuery(boolean useProxy) {
        var config = useProxy
                ? new ResolvedAiProviderConfig(3L, AiProviderType.APIMART, "https://apimart.invalid",
                        "gpt-image-2-official", "apimart-key", AiProxyType.HTTP, "127.0.0.1", server.getAddress().getPort(), null, null)
                : resolvedConfig(AiModelType.IMAGE, "gpt-image-2-official");
        when(configService.resolveOwned(7L, 3L, AiModelType.IMAGE)).thenReturn(Optional.of(config));
        var snapshot = GenerationConfigSnapshot.from(config);
        var input = new ImageGenerationChange(GenerationProviderKey.APIMART, 3L, config.defaultModel(),
                "角色正面全身", 1024, 1536, snapshot);
        var job = GenerationJob.builder().jobId("job-refusal").userId(7L).provider(input.provider()).configId(3L)
                .configSnapshotJson(codec.write(snapshot)).requestJson(codec.write(input))
                .status(GenerationJobStatus.SUBMITTING).build();
        var provider = new ApiMartImageProvider(imageConfigs, clients, generationProperties, codec,
                mediaStorage, uploadClient, mock(GenerationCancellationChecker.class));
        server.stop(0);
        server = null;
        assertThatThrownBy(() -> provider.submit(job)).isInstanceOfSatisfying(GenerationException.class,
                failure -> assertThat(failure.error()).isEqualTo(GenerationError.CONNECTION_FAILED));
        job.setProviderJobId("task_img_001");
        job.setStatus(GenerationJobStatus.SUBMITTED);
        assertThatThrownBy(() -> provider.query(job)).isInstanceOfSatisfying(GenerationException.class,
                failure -> assertThat(failure.error()).isEqualTo(GenerationError.TRANSIENT));
    }

    @Test
    void distinguishesDnsErrorsFromPotentiallyAcceptedRequests() {
        var unresolved = GenerationException.submissionFailure(new RuntimeException(new UnknownHostException("private-host")));
        assertThat(unresolved.error()).isEqualTo(GenerationError.CONNECTION_FAILED);
        assertThat(unresolved.displayMessage()).doesNotContain("private-host");
        assertThat(GenerationException.submissionFailure(new SocketTimeoutException()).error())
                .isEqualTo(GenerationError.SUBMISSION_UNKNOWN);
        assertThat(GenerationException.submissionFailure(new SocketException("reset")).error())
                .isEqualTo(GenerationError.SUBMISSION_UNKNOWN);
    }

    private GenerationJob imageJobWithReferences() throws Exception {
        var resolved = resolvedConfig(AiModelType.IMAGE, "gpt-image-2-official");
        when(configService.resolveOwned(7L, 3L, AiModelType.IMAGE)).thenReturn(Optional.of(resolved));
        byte[] samplePng = createImageBytes("png");
        when(mediaStorage.readImageInput(anyString(), anyLong(), anyInt())).thenReturn(samplePng);
        var subject = new ImageReference(1L, 1L, "SUBJECT", "/uploads/generated/hero-front.png");
        var style = new ImageReference(2L, 2L, "STYLE_ANCHOR", "/uploads/generated/style-anchor.png");
        var input = imageConfigs.canonicalize(
                new ImageGenerationChange(GenerationProviderKey.APIMART, 3L, "gpt-image-2-official",
                        "月下溪流中的青铜古镜", 1920, 1080, null, List.of(subject, style, subject)), 7L);
        return GenerationJob.builder()
                .jobId("job-img-1").userId(7L).projectId(5L).targetVisualId(88L)
                .provider(GenerationProviderKey.APIMART).configId(3L)
                .configSnapshotJson(codec.write(GenerationConfigSnapshot.from(resolved)))
                .requestJson(codec.write(input)).status(GenerationJobStatus.SUBMITTING).build();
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
