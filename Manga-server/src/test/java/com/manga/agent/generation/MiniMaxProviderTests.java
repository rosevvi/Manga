package com.manga.agent.generation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.blueprint.ModelSnapshot;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.model.OpenAiCompatibleChatModelProvider;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import com.manga.common.exception.BusinessException;
import com.manga.config.properties.ExternalHttpProperties;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.AiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.integration.ai.MiniMaxEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.service.AiProviderConfigService;
import com.sun.net.httpserver.HttpServer;
import com.manga.service.MediaStorageService;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.model.ToolSchema;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 只向本机发送真实序列化的请求，验证 AgentScope、图片和异步视频的协议。 */
class MiniMaxProviderTests {
    private static final String PREFIX = "/private/minimax";
    private final ObjectMapper mapper = new ObjectMapper();
    private final ExternalHttpClientFactory clients = new ExternalHttpClientFactory(
            new ExternalHttpProperties(Duration.ofSeconds(5), Duration.ofSeconds(5)));
    private final AiProviderConfigService configs = mock(AiProviderConfigService.class);
    private final List<String> paths = new CopyOnWriteArrayList<>();
    private final List<String> auth = new CopyOnWriteArrayList<>();
    private final List<JsonNode> bodies = new CopyOnWriteArrayList<>();
    private final ValidatorFactory validators = Validation.buildDefaultValidatorFactory();
    private final ChangeSetCodec codec = new ChangeSetCodec(mapper, validators.getValidator());
    private HttpServer server;
    private String local;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        local = "http://127.0.0.1:" + server.getAddress().getPort() + PREFIX;
        server.start();
    }

    private void respond(String path, int status, String body) {
        server.createContext(PREFIX + path, exchange -> {
            try (exchange) {
                paths.add(exchange.getRequestMethod() + " " + exchange.getRequestURI().getPath());
                auth.add(exchange.getRequestHeaders().getFirst("Authorization"));
                if ("POST".equals(exchange.getRequestMethod())) bodies.add(mapper.readTree(exchange.getRequestBody()));
                exchange.getResponseHeaders().set("Content-Type", path.endsWith("completions")
                        ? "text/event-stream" : "application/json");
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
    }

    @AfterEach
    void stop() {
        server.stop(0);
        validators.close();
    }

    @Test
    void streamsAssistantWithToolsAndSeparatedReasoning() {
        respond("/v1/chat/completions", 200, """
                data: {"id":"t1","model":"MiniMax-M3","choices":[{"index":0,"delta":{"role":"assistant","content":"ok"},"finish_reason":"stop"}]}

                data: [DONE]

                """);
        var provider = new OpenAiCompatibleChatModelProvider();
        assertThat(provider.supportedTypes()).contains(AiProviderType.MINIMAX);
        var saved = AiProviderConfig.builder().providerType(AiProviderType.MINIMAX).build();
        var snapshot = new ModelSnapshot(2L, AiProviderType.MINIMAX, local + "/v1", "MiniMax-M3", "test", 32768);
        try (var model = provider.create(saved, snapshot, "fixture", null)) {
            var user = Msg.builderForRole(MsgRole.USER).name("user").textContent("hello").build();
            var tool = ToolSchema.builder().name("read_project").description("Read")
                    .parameters(Map.of("type", "object", "properties", Map.of())).build();
            var chunks = model.model().stream(List.of(user), List.of(tool), null)
                    .collectList().block(Duration.ofSeconds(8));
            assertThat(chunks).isNotEmpty();
        }
        assertThat(paths).containsExactly("POST " + PREFIX + "/v1/chat/completions");
        assertThat(auth).containsExactly("Bearer fixture");
        JsonNode request = bodies.getFirst();
        assertThat(request.path("reasoning_split").asBoolean()).isTrue();
        assertThat(request.path("stream").asBoolean()).isTrue();
        assertThat(request.at("/tools/0/function/name").asText()).isEqualTo("read_project");
    }

    private ResolvedAiProviderConfig config(AiModelType type, String model) {
        var config = new ResolvedAiProviderConfig(3L, AiProviderType.MINIMAX, local + "/v1", model,
                "fixture", AiProxyType.NONE, null, null, null, null);
        when(configs.resolveOwned(7L, 3L, type)).thenReturn(Optional.of(config));
        return config;
    }

    private GenerationJob job(ResolvedAiProviderConfig config, Object request) {
        return GenerationJob.builder().userId(7L).configId(3L).jobId("test")
                .configSnapshotJson(codec.write(GenerationConfigSnapshot.from(config)))
                .requestJson(codec.write(request)).status(GenerationJobStatus.SUBMITTING).build();
    }

    @Test
    void submitsBoundedPngRequest() {
        respond("/v1/images/generations", 200, """
                {"data":[{"b64_json":"aW1hZ2U="}]}
                """);
        var config = config(AiModelType.IMAGE, "Gateway/My-Image");
        var images = new ImageGenerationConfigService(configs, null);
        var props = mock(GenerationProperties.class);
        when(props.maxMediaBytes()).thenReturn(1024 * 1024);
        var provider = new MiniMaxImageProvider(images, clients, props, codec, mapper, null, null);
        var change = images.canonicalize(new ImageGenerationChange(8L, provider.key(), 3L, config.defaultModel(),
                "portrait", 1024, 1536, null), 7L);
        var result = provider.submit(job(config, change));
        assertThat(result.snapshot().imageBase64()).isEqualTo("aW1hZ2U=");
        assertThat(bodies.getFirst().path("response_format").asText()).isEqualTo("b64_json");
        assertThat(bodies.getFirst().path("output_format").asText()).isEqualTo("png");
        assertThat(bodies.getFirst().path("size").asText()).isEqualTo("1024x1536");
    }

    @Test
    void freezesAndPollsVideoWithoutSubmittingTwice() {
        respond("/v2/video_generation", 200, """
                {"task_id":"v123"}
                """);
        respond("/v2/query/video_generation/v123", 200, """
                {"task":{"id":"v123","status":"succeeded","content":{"url":"https://cdn.hailuoai.com/demo.mp4"}}}
                """);
        var config = config(AiModelType.VIDEO, "MiniMax-H3");
        var videos = new VideoGenerationConfigService(null, configs, null);
        var provider = new MiniMaxVideoProvider(videos, clients, null, codec, null);
        var change = videos.canonicalize(new VideoGenerationChange(4L, 3L, "test", 6, "16:9", null, null,
                VideoGenerationMode.KEYFRAME, "https://example.org/a.png", "https://example.org/b.png", null, null,
                new VideoOutputSettings("2K", false, null, null)), 7L);
        var job = job(config, change);
        assertThat(videos.canonicalize(codec.read(job.getRequestJson(), VideoGenerationChange.class), 7L))
                .isEqualTo(change);
        var result = provider.submit(job);
        assertThat(result.providerJobId()).isEqualTo("v123");
        job.setProviderJobId(result.providerJobId());
        job.setStatus(result.snapshot().status());
        assertThat(provider.query(job).resultUrl()).isEqualTo("https://cdn.hailuoai.com/demo.mp4");
        assertThat(paths).containsExactly("POST " + PREFIX + "/v2/video_generation",
                "GET " + PREFIX + "/v2/query/video_generation/v123");
        assertThat(auth).containsOnly("Bearer fixture");
        JsonNode body = bodies.getFirst();
        assertThat(body.path("resolution").asText()).isEqualTo("2K");
        assertThat(body.path("generate_audio").booleanValue()).isFalse();
        assertThat(body.path("ratio").asText()).isEqualTo("adaptive");
        assertThat(body.at("/content/1/role").asText()).isEqualTo("first_frame");
        assertThat(body.at("/content/2/role").asText()).isEqualTo("last_frame");
    }

    @Test
    void rejectsUnknownSubmitResultAndDoesNotRetry() {
        respond("/v2/video_generation", 503, "{}");
        var config = config(AiModelType.VIDEO, "MiniMax-H3-Max");
        var videos = new VideoGenerationConfigService(null, configs, null);
        var provider = new MiniMaxVideoProvider(videos, clients, null, codec, null);
        var change = videos.canonicalize(new VideoGenerationChange(4L, 3L, "test", 6, "9:16", null, null,
                VideoGenerationMode.REFERENCE, null, null, List.of("https://example.org/a.jpg"),
                List.of("https://example.org/audio.mp3"), new VideoOutputSettings("480P", true, null, "quality")), 7L);
        assertThatThrownBy(() -> provider.submit(job(config, change))).isInstanceOfSatisfying(GenerationException.class,
                error -> assertThat(error.error()).isEqualTo(GenerationError.SUBMISSION_UNKNOWN));
        assertThat(paths).hasSize(1);
        assertThat(bodies.getFirst().at("/content/2/role").asText()).isEqualTo("reference_audio");
        assertThat(bodies.getFirst().at("/extra/prompt_expansion_mode").asText()).isEqualTo("quality");
    }

    @Test
    void acceptsCustomGatewaysAndKeepsHttpDownloadsOnTheSameOrigin() {
        assertThat(MiniMaxEndpoint.supports("https://api.minimax.cn")).isTrue();
        assertThat(MiniMaxEndpoint.supports("https://gateway.lan:8443/ai/minimax")).isTrue();
        assertThat(MiniMaxEndpoint.supports(local + "/v1/")).isTrue();
        assertThat(MiniMaxEndpoint.v1BaseUrl(local + "/v2/")).isEqualTo(local + "/v1");
        for (String invalid : List.of("ftp://gateway.lan", "https://user@gateway.lan", "http://host:99999",
                local + "?key=abc", local + "#fragment")) {
            assertThat(MiniMaxEndpoint.supports(invalid)).isFalse();
        }
        var provider = new MiniMaxVideoProvider(null, clients, null, codec, null);
        assertThat(provider.downloadUri(local + "/file.mp4", local).toString()).isEqualTo(local + "/file.mp4");
        assertThatThrownBy(() -> provider.downloadUri("http://other.lan/file.mp4", local))
                .isInstanceOf(GenerationException.class);
    }

    @Test
    void vectronUploadsOnceAndUsesExactModelAndFileId() {
        List<String> uploads = new CopyOnWriteArrayList<>();
        server.createContext(PREFIX + "/v1/h3/files/upload", exchange -> {
            try (exchange) {
                auth.add(exchange.getRequestHeaders().getFirst("Authorization"));
                uploads.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                byte[] bytes = "{\"id\":\"241581705087946753\"}".getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        respond("/v2/video_generation", 200, "{\"task_id\":\"123\"}");
        respond("/v2/query/video_generation/123", 200, "{\"task\":{\"id\":\"123\",\"status\":\"running\"}}");
        var config = new ResolvedAiProviderConfig(3L, AiProviderType.VECTRON_MINIMAX, local + "/v2",
                "Gateway/My-H3", "fixture", AiProxyType.NONE, null, null, null, null);
        when(configs.resolveOwned(7L, 3L, AiModelType.VIDEO)).thenReturn(Optional.of(config));
        var storage = mock(MediaStorageService.class);
        String ref = "/uploads/keyframe.png";
        when(storage.readVideoInput(ref, 7L, false, 30 * 1024 * 1024)).thenReturn(new byte[]{1, 2});
        var videos = new VideoGenerationConfigService(null, configs, null);
        var provider = new VectronMiniMaxVideoProvider(videos, clients, null, codec, storage);
        var change = videos.canonicalize(new VideoGenerationChange(4L, 3L, "test", 15, "16:9", null, null,
                VideoGenerationMode.KEYFRAME, ref, ref, null, null, new VideoOutputSettings("480P", true, null, null)), 7L);
        var job = job(config, change);
        job.setProviderJobId(provider.submit(job).providerJobId());
        assertThat(provider.query(job).status()).isEqualTo(GenerationJobStatus.RUNNING);
        assertThat(uploads).singleElement().asString().contains("video_generation_input", "filename=\"input.png\"");
        assertThat(auth).hasSize(3).containsOnly("Bearer fixture");
        JsonNode body = bodies.getFirst();
        assertThat(body.path("model").asText()).isEqualTo("Gateway/My-H3");
        assertThat(body.path("duration").asInt()).isEqualTo(15);
        assertThat(body.at("/content/1/image_url/url").asText()).isEqualTo("mm_file://241581705087946753");
    }

    private GenerationJob cancellableJob() {
        var config = new ResolvedAiProviderConfig(3L, AiProviderType.VECTRON_MINIMAX, local + "/v2",
                "Gateway/My-H3", "fixture", AiProxyType.NONE, null, null, null, null);
        when(configs.resolveOwned(7L, 3L, AiModelType.VIDEO)).thenReturn(Optional.of(config));
        var job = job(config, Map.of());
        job.setProviderJobId("123");
        job.setStatus(GenerationJobStatus.SUBMITTED);
        job.setCancelRequested(true);
        return job;
    }

    @Test
    void vectronCancelsOnlyTheVerifiedRemoteTask() {
        var provider = new VectronMiniMaxVideoProvider(new VideoGenerationConfigService(null, configs, null),
                clients, null, codec, null);
        respond("/v2/query/video_generation/123", 200, "{\"task\":{\"id\":\"123\",\"status\":\"queued\"}}");
        respond("/v2/video_generation/123", 200, "{\"task\":{\"id\":\"123\",\"status\":\"cancelled\"}}");

        assertThat(provider.cancel(cancellableJob()).status()).isEqualTo(GenerationJobStatus.CANCELLED);
        assertThat(paths).containsExactly("GET " + PREFIX + "/v2/query/video_generation/123",
                "DELETE " + PREFIX + "/v2/video_generation/123");
        assertThat(auth).hasSize(2).containsOnly("Bearer fixture");
    }

    @Test
    void vectronDistinguishesRejectedCancellationFromRemoteConfirmation() {
        var provider = new VectronMiniMaxVideoProvider(new VideoGenerationConfigService(null, configs, null),
                clients, null, codec, null);
        respond("/v2/query/video_generation/123", 200, "{\"task\":{\"id\":\"123\",\"status\":\"running\"}}");
        respond("/v2/video_generation/123", 409, "{\"error\":\"already running\"}");
        var job = cancellableJob();
        job.setStatus(GenerationJobStatus.RUNNING);
        var result = provider.cancel(job);
        assertThat(result.errorMessage()).contains("未确认取消", "409");
        assertThat(paths).containsExactly("GET " + PREFIX + "/v2/query/video_generation/123",
                "DELETE " + PREFIX + "/v2/video_generation/123");
    }

    @Test
    void vectronDoesNotDeleteCompletedOrMismatchedTasks() {
        var provider = new VectronMiniMaxVideoProvider(new VideoGenerationConfigService(null, configs, null),
                clients, null, codec, null);
        respond("/v2/query/video_generation/123", 200, "{\"task\":{\"id\":\"123\",\"status\":\"succeeded\"}}");
        respond("/v2/query/video_generation/456", 200, "{\"task\":{\"id\":\"789\",\"status\":\"queued\"}}");
        var job = cancellableJob();
        assertThat(provider.cancel(job).status()).isEqualTo(GenerationJobStatus.CANCELLED);
        job.setProviderJobId("456");
        assertThatThrownBy(() -> provider.cancel(job)).isInstanceOf(GenerationException.class);
        assertThat(paths).containsExactly("GET " + PREFIX + "/v2/query/video_generation/123",
                "GET " + PREFIX + "/v2/query/video_generation/456");
    }

    @Test
    void vectronAcceptsWrappedFileIdsAndSurfacesUploadErrors() throws IOException {
        for (String json : List.of(
                "{\"file\":{\"id\":241581705087946753},\"base_resp\":{\"status_code\":0}}",
                "{\"data\":{\"file_id\":\"241581705087946753\"}}",
                "{\"data\":{\"file\":{\"id\":\"241581705087946753\"}}}")) {
            assertThat(VectronMiniMaxVideoProvider.uploadedFileId(mapper.readTree(json)))
                    .isEqualTo("241581705087946753");
        }
        assertThatThrownBy(() -> VectronMiniMaxVideoProvider.uploadedFileId(mapper.readTree("""
                {"id":"requestId","base_resp":{"status_code":2028,"status_msg":"invalid image Bearer abcdefgh12345"}}
                """))).isInstanceOf(GenerationException.class).hasMessageContaining("2028")
                .hasMessageContaining("invalid image").hasMessageNotContaining("abcdefgh12345");
        assertThatThrownBy(() -> VectronMiniMaxVideoProvider.uploadedFileId(mapper.readTree("""
                {"error":{"code":"bad_audio","message":"unsupported format"}}
                """))).hasMessageContaining("bad_audio").hasMessageContaining("unsupported format");
        assertThatThrownBy(() -> VectronMiniMaxVideoProvider.uploadedFileId(mapper.readTree("""
                {"file_id":"../invalid"}
                """))).hasMessageContaining("格式无效");
    }

    @Test
    void rejectsIncompatibleOutputOptions() {
        assertThat(VideoOutputOptions.forModel(AiProviderType.VECTRON_MINIMAX, "Private/flash").maxReferenceImages())
                .isEqualTo(9);
        assertThat(VideoOutputOptions.forModel(AiProviderType.AGNES, "Private/flash").maxReferenceImages())
                .isEqualTo(8);
        var change = new VideoGenerationChange(4L, 3L, "test", 4, "16:9", null, null,
                null, null, null, null, null, new VideoOutputSettings("2K", null, 42, null));
        VideoOutputOptions.forModel(AiProviderType.AGNES, AgnesVideoModel.STANDARD.id()).validate(change);
        assertThatThrownBy(() -> VideoOutputOptions.forModel(AiProviderType.AGNES, AgnesVideoModel.FLASH.id())
                .validate(change)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> VideoOutputOptions.forModel(AiProviderType.MINIMAX, "MiniMax-H3")
                .validate(change)).isInstanceOf(BusinessException.class);
    }
}
