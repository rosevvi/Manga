package com.manga.agent.generation;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import com.manga.common.exception.BusinessException;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.AiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.integration.ai.AgnesEndpoint;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.repository.AiProviderConfigRepository;
import com.manga.service.AiProviderConfigService;
import com.manga.service.MediaStorageService;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.buffer.DefaultDataBufferFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 覆盖 Agnes 图片配置冻结和同步提交协议。 */
class AgnesImageProviderTests {
    private static final long USER_ID = 8L;
    private static final long CONFIG_ID = 12L;
    private static final String MODEL = AgnesImageModel.FLASH_2_5.id();

    @Test
    void resolvesOwnedImageConfigAndValidatesModelAndNativeDimensions() {
        var configs = mock(AiProviderConfigService.class);
        var repository = mock(AiProviderConfigRepository.class);
        var imageConfigs = new ImageGenerationConfigService(configs, repository);
        var saved = AiProviderConfig.builder().id(CONFIG_ID).name("Agnes 图片").providerType(AiProviderType.AGNES)
                .modelType(AiModelType.IMAGE).enabled(true).baseUrl(AgnesEndpoint.BASE_URL)
                .defaultModel(MODEL).apiKeyCiphertext("test-only").build();
        when(repository.findAllOwnedBy(USER_ID)).thenReturn(List.of(saved));
        var choice = imageConfigs.options(USER_ID).getFirst();
        assertThat(choice.provider()).isEqualTo(GenerationProviderKey.AGNES);
        assertThat(choice.sizes()).containsExactly("1024x1024", "1248x832", "832x1248");

        var resolved = config(AgnesEndpoint.BASE_URL, MODEL);
        when(configs.resolveOwned(USER_ID, CONFIG_ID, AiModelType.IMAGE)).thenReturn(Optional.of(resolved));
        var approved = imageConfigs.canonicalize(input(MODEL, 832, 1248), USER_ID);
        assertThat(approved.model()).isEqualTo(MODEL);
        assertThat(approved.configSnapshot()).isEqualTo(GenerationConfigSnapshot.from(resolved));
        assertThatThrownBy(() -> imageConfigs.canonicalize(input(MODEL, 1024, 1536), USER_ID)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> imageConfigs.canonicalize(input(AgnesImageModel.FLASH_2_1.id(), 832, 1248), USER_ID))
                .isInstanceOf(BusinessException.class);

        var customEndpoint = "https://api.agnes-ai.cn/v1";
        var customModel = "agnes-image-custom";
        var customSaved = AiProviderConfig.builder().id(CONFIG_ID + 1).name("Agnes 国内站").providerType(AiProviderType.AGNES)
                .modelType(AiModelType.IMAGE).enabled(true).baseUrl(customEndpoint)
                .defaultModel(customModel).apiKeyCiphertext("test-only").build();
        when(repository.findAllOwnedBy(USER_ID)).thenReturn(List.of(customSaved));
        var customChoice = imageConfigs.options(USER_ID).getFirst();
        assertThat(customChoice.provider()).isEqualTo(GenerationProviderKey.AGNES);
        assertThat(customChoice.model()).isEqualTo(customModel);
        assertThat(customChoice.supportsReferences()).isTrue();

        var customResolved = config(customEndpoint, customModel);
        when(configs.resolveOwned(USER_ID, CONFIG_ID, AiModelType.IMAGE)).thenReturn(Optional.of(customResolved));
        var customApproved = imageConfigs.canonicalize(input(customModel, 832, 1248), USER_ID);
        assertThat(customApproved.model()).isEqualTo(customModel);
        assertThat(customApproved.configSnapshot()).isEqualTo(GenerationConfigSnapshot.from(customResolved));

        when(configs.resolveOwned(USER_ID, CONFIG_ID, AiModelType.IMAGE))
                .thenReturn(Optional.of(config("ftp://api.agnes-ai.cn/v1", MODEL)));
        assertThatThrownBy(() -> imageConfigs.canonicalize(input(MODEL, 832, 1248), USER_ID)).isInstanceOf(BusinessException.class);
        when(configs.resolveOwned(USER_ID, CONFIG_ID, AiModelType.IMAGE))
                .thenReturn(Optional.of(config("https://user:pass@api.agnes-ai.cn/v1", MODEL)));
        assertThatThrownBy(() -> imageConfigs.canonicalize(input(MODEL, 832, 1248), USER_ID)).isInstanceOf(BusinessException.class);
    }

    @Test
    void acceptsCustomImageDownloadUrlsAndRejectsMalformedSchemes() {
        assertThat(AgnesImageProvider.resultUri("https://oss.agnes-ai.cn/outputs/render?token=abc").toString())
                .isEqualTo("https://oss.agnes-ai.cn/outputs/render?token=abc");
        assertThatThrownBy(() -> AgnesImageProvider.resultUri("ftp://oss.agnes-ai.cn/output.png"))
                .isInstanceOf(GenerationException.class);
        assertThatThrownBy(() -> AgnesImageProvider.resultUri("https://user:pass@oss.agnes-ai.cn/output.png"))
                .isInstanceOf(GenerationException.class);
        assertThatThrownBy(() -> AgnesImageProvider.resultUri("https://oss.agnes-ai.cn/output.png#frag"))
                .isInstanceOf(GenerationException.class);
    }

    @Test
    void submitsDocumentedBase64Request() throws Exception {
        var imageConfigs = mock(ImageGenerationConfigService.class);
        var clients = mock(ExternalHttpClientFactory.class);
        var resolved = config(AgnesEndpoint.BASE_URL, MODEL);
        when(imageConfigs.resolve(GenerationProviderKey.AGNES, CONFIG_ID, USER_ID)).thenReturn(resolved);
        var client = WebClient.builder().baseUrl(AgnesEndpoint.VERSIONED_URL).exchangeFunction(request -> {
            assertThat(request.url().toString()).isEqualTo(AgnesEndpoint.VERSIONED_URL + "/images/generations");
            assertThat(request.headers().getFirst(HttpHeaders.AUTHORIZATION)).isEqualTo("Bearer test-only");
            return Mono.just(ClientResponse.create(HttpStatus.OK).header(HttpHeaders.CONTENT_TYPE, "application/json")
                    .body("{\"data\":[{\"b64_json\":\"aW1hZ2U=\",\"url\":null}]}").build());
        }).build();
        when(clients.createBoundedWebClient(eq(AgnesEndpoint.VERSIONED_URL), any(), any(), anyInt())).thenReturn(client);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var mapper = new ObjectMapper();
            var codec = new ChangeSetCodec(mapper, factory.getValidator());
            var image = new AgnesImageProvider(imageConfigs, clients, properties(), codec, mapper,
                    mock(MediaStorageService.class));
            var registry = new GenerationProviderRegistry(List.of(image));
            var input = input(MODEL, 1248, 832);
            var job = GenerationJob.builder().jobId("image-job").provider(GenerationProviderKey.AGNES)
                    .configId(CONFIG_ID).userId(USER_ID)
                    .requestJson(codec.write(input)).configSnapshotJson(codec.write(GenerationConfigSnapshot.from(resolved))).build();
            var request = mapper.valueToTree(image.requestBody(input));
            assertThat(request).isEqualTo(mapper.readTree("""
                    {"model":"%s","prompt":"A coastal town","size":"1K","ratio":"3:2","return_base64":true}
                    """.formatted(MODEL)));
            assertThat(registry.require(job)).isSameAs(image);
            assertThat(image.idempotentSubmission()).isFalse();
            var response = image.submit(job);
            assertThat(response.providerJobId()).isNull();
            assertThat(response.snapshot().status()).isEqualTo(GenerationJobStatus.MATERIALIZING);
            assertThat(response.snapshot().imageBase64()).isEqualTo("aW1hZ2U=");
        }
    }

    @Test
    void logsDownloadDiagnosticSummaryWithoutLeakingSignedUrlOrBody() throws Exception {
        var imageConfigs = mock(ImageGenerationConfigService.class);
        var clients = mock(ExternalHttpClientFactory.class);
        var resolved = config(AgnesEndpoint.BASE_URL, MODEL);
        when(imageConfigs.resolve(GenerationProviderKey.AGNES, CONFIG_ID, USER_ID)).thenReturn(resolved);

        Logger logger = (Logger) LoggerFactory.getLogger(AgnesImageProvider.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var mapper = new ObjectMapper();
            var codec = new ChangeSetCodec(mapper, factory.getValidator());
            var provider = new AgnesImageProvider(imageConfigs, clients, properties(), codec, mapper,
                    mock(MediaStorageService.class));
            String signedUrl = "https://storage.googleapis.com/agnes-aigc/xxx.png?X-Goog-Signature=secret-sig-123";
            var job = GenerationJob.builder()
                    .jobId("job-diag-1")
                    .provider(GenerationProviderKey.AGNES)
                    .configId(CONFIG_ID)
                    .userId(USER_ID)
                    .resultUrl(signedUrl)
                    .configSnapshotJson(codec.write(GenerationConfigSnapshot.from(resolved)))
                    .build();

            // 1. HTTP 503：记录 jobId、httpStatus=503 与错误码，不泄露签名 URL 或响应正文
            var serverErrorClient = WebClient.builder().baseUrl(AgnesEndpoint.BASE_URL).exchangeFunction(request ->
                    Mono.just(ClientResponse.create(HttpStatus.SERVICE_UNAVAILABLE)
                            .header(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_PLAIN_VALUE)
                            .body("sensitive-upstream-body").build())).build();
            when(clients.createBoundedWebClient(eq(AgnesEndpoint.BASE_URL), any(), any(), anyInt()))
                    .thenReturn(serverErrorClient);
            assertThatThrownBy(() -> provider.download(job))
                    .isInstanceOf(GenerationException.class)
                    .extracting(ex -> ((GenerationException) ex).error())
                    .isEqualTo(GenerationError.STORAGE);

            // 2. HTTP 404：记录 jobId、httpStatus=404 与 RESULT_EXPIRED
            var expiredClient = WebClient.builder().baseUrl(AgnesEndpoint.BASE_URL).exchangeFunction(request ->
                    Mono.just(ClientResponse.create(HttpStatus.NOT_FOUND).build())).build();
            when(clients.createBoundedWebClient(eq(AgnesEndpoint.BASE_URL), any(), any(), anyInt()))
                    .thenReturn(expiredClient);
            assertThatThrownBy(() -> provider.download(job))
                    .isInstanceOf(GenerationException.class)
                    .extracting(ex -> ((GenerationException) ex).error())
                    .isEqualTo(GenerationError.RESULT_EXPIRED);

            // 3. 网络异常（异常消息里含签名 URL）：只记录 jobId 与异常类型，不泄露签名链接
            var timeoutClient = WebClient.builder().baseUrl(AgnesEndpoint.BASE_URL).exchangeFunction(request ->
                    Mono.error(new RuntimeException("Read failed for " + signedUrl, new SocketTimeoutException("Read timed out"))))
                    .build();
            when(clients.createBoundedWebClient(eq(AgnesEndpoint.BASE_URL), any(), any(), anyInt()))
                    .thenReturn(timeoutClient);
            assertThatThrownBy(() -> provider.download(job))
                    .isInstanceOf(GenerationException.class)
                    .extracting(ex -> ((GenerationException) ex).error())
                    .isEqualTo(GenerationError.STORAGE);

            List<String> messages = appender.list.stream().map(ILoggingEvent::getFormattedMessage).toList();
            assertThat(messages).hasSize(3);
            assertThat(messages.get(0)).contains("jobId=job-diag-1", "httpStatus=503", "GENERATION_STORAGE");
            assertThat(messages.get(1)).contains("jobId=job-diag-1", "httpStatus=404", "GENERATION_RESULT_EXPIRED");
            assertThat(messages.get(2)).contains("jobId=job-diag-1", "exceptionType=RuntimeException",
                    "causeType=SocketTimeoutException", "GENERATION_STORAGE");
            assertThat(messages).allSatisfy(msg -> assertThat(msg)
                    .doesNotContain("secret-sig-123")
                    .doesNotContain("X-Goog-Signature")
                    .doesNotContain("storage.googleapis.com")
                    .doesNotContain("sensitive-upstream-body"));
        } finally {
            logger.detachAppender(appender);
        }
    }

    @Test
    void normalizesDownloadedJpegAndEnforcesSharedDimensionCap() throws Exception {
        var imageConfigs = mock(ImageGenerationConfigService.class);
        var clients = mock(ExternalHttpClientFactory.class);
        var resolved = config(AgnesEndpoint.BASE_URL, MODEL);
        when(imageConfigs.resolve(GenerationProviderKey.AGNES, CONFIG_ID, USER_ID)).thenReturn(resolved);

        BufferedImage sample = new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream jpegOut = new ByteArrayOutputStream();
        ImageIO.write(sample, "jpg", jpegOut);
        byte[] jpegBytes = jpegOut.toByteArray();

        BufferedImage oversize = new BufferedImage(GeneratedImageValidator.MAX_DIMENSION + 1, 1, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream oversizePngOut = new ByteArrayOutputStream();
        ImageIO.write(oversize, "png", oversizePngOut);
        byte[] oversizePngBytes = oversizePngOut.toByteArray();

        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var mapper = new ObjectMapper();
            var codec = new ChangeSetCodec(mapper, factory.getValidator());
            var provider = new AgnesImageProvider(imageConfigs, clients, properties(), codec, mapper,
                    mock(MediaStorageService.class));
            var job = GenerationJob.builder()
                    .jobId("job-img-norm")
                    .provider(GenerationProviderKey.AGNES)
                    .configId(CONFIG_ID)
                    .userId(USER_ID)
                    .resultUrl("https://storage.googleapis.com/agnes-aigc/result.jpg")
                    .configSnapshotJson(codec.write(GenerationConfigSnapshot.from(resolved)))
                    .build();

            var jpegClient = WebClient.builder().baseUrl(AgnesEndpoint.BASE_URL).exchangeFunction(request ->
                    Mono.just(ClientResponse.create(HttpStatus.OK)
                            .header(HttpHeaders.CONTENT_TYPE, MediaType.IMAGE_JPEG_VALUE)
                            .body(Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(jpegBytes)))
                            .build())).build();
            when(clients.createBoundedWebClient(eq(AgnesEndpoint.BASE_URL), any(), any(), anyInt()))
                    .thenReturn(jpegClient);
            byte[] normalizedPng = provider.download(job);
            assertThat(normalizedPng).startsWith((byte) 0x89, (byte) 'P', (byte) 'N', (byte) 'G');

            var oversizeClient = WebClient.builder().baseUrl(AgnesEndpoint.BASE_URL).exchangeFunction(request ->
                    Mono.just(ClientResponse.create(HttpStatus.OK)
                            .header(HttpHeaders.CONTENT_TYPE, MediaType.IMAGE_PNG_VALUE)
                            .body(Flux.just(DefaultDataBufferFactory.sharedInstance.wrap(oversizePngBytes)))
                            .build())).build();
            when(clients.createBoundedWebClient(eq(AgnesEndpoint.BASE_URL), any(), any(), anyInt()))
                    .thenReturn(oversizeClient);
            assertThatThrownBy(() -> provider.download(job))
                    .isInstanceOf(GenerationException.class)
                    .extracting(ex -> ((GenerationException) ex).error())
                    .isEqualTo(GenerationError.PROTOCOL);
        }
    }

    @Test
    void sendsFrozenImagesInOrderAndPreservesManualPrompt() {
        var storage = mock(MediaStorageService.class);
        when(storage.readImageInput(eq("/uploads/a.png"), eq(USER_ID), anyInt())).thenReturn(new byte[]{1});
        when(storage.readImageInput(eq("/uploads/b.jpg"), eq(USER_ID), anyInt())).thenReturn(new byte[]{2});
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var mapper = new ObjectMapper();
            var codec = new ChangeSetCodec(mapper, factory.getValidator());
            var provider = new AgnesImageProvider(new ImageGenerationConfigService(null, null),
                    mock(ExternalHttpClientFactory.class), properties(), codec, mapper, storage);
            var input = new ImageGenerationChange(GenerationProviderKey.AGNES, CONFIG_ID, MODEL,
                    "水下的镜缘", 1248, 832, GenerationConfigSnapshot.from(config(AgnesEndpoint.BASE_URL, MODEL)),
                    List.of(new ImageReference(1L, 2L, "主体", "/uploads/a.png"),
                            new ImageReference(3L, 4L, "构图", "/uploads/b.jpg")));
            var request = provider.prepareRequest(GenerationJob.builder().userId(USER_ID).build(), input);
            var body = codec.tree(codec.write(request.body()));
            assertThat(body.get("prompt").asText()).isEqualTo(input.prompt());
            assertThat(body.at("/extra_body/image/0").asText()).isEqualTo("data:image/png;base64,AQ==");
            assertThat(body.at("/extra_body/image/1").asText()).isEqualTo("data:image/jpeg;base64,Ag==");
        }
    }

    private GenerationProperties properties() {
        return new GenerationProperties(4, 40, 20, 4, 2, Duration.ofMinutes(20), Duration.ofSeconds(10),
                Duration.ofMinutes(5), Duration.ofHours(24), Duration.ofSeconds(15), 1024 * 1024,
                Duration.ofMinutes(5), "", Duration.ofMinutes(5));
    }

    private ResolvedAiProviderConfig config(String address, String model) {
        return new ResolvedAiProviderConfig(CONFIG_ID, AiProviderType.AGNES, address, model, "test-only",
                AiProxyType.NONE, null, null, null, null);
    }

    private ImageGenerationChange input(String model, int width, int height) {
        return new ImageGenerationChange(GenerationProviderKey.AGNES, CONFIG_ID, model, "A coastal town", width, height, null);
    }
}
