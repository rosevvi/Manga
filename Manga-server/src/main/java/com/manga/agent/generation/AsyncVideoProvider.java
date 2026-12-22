package com.manga.agent.generation;

import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.prompt.ProjectArtStyleResolver;
import com.manga.agent.prompt.VisualPromptFormatter;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.entity.GenerationJob;
import com.manga.entity.MangaProject;
import com.manga.integration.ai.AiProviderProxySettings;
import com.manga.integration.http.ExternalHttpClientFactory;
import com.manga.repository.ProjectRepository;
import com.manga.service.MediaStorageService;
import com.manga.service.storage.GeneratedMediaFormat;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** 视频作业共用快照校验、受限网络请求、参考素材读取和无凭据下载。 */
@RequiredArgsConstructor
@Slf4j
abstract class AsyncVideoProvider implements GenerationProvider {
    private static final int RESPONSE_LIMIT = 64 * 1024;
    private static final int MAX_LOCAL_IMAGE_BYTES = 8 * 1024 * 1024;
    private static final int MAX_LOCAL_AUDIO_BYTES = 15 * 1024 * 1024;
    protected static final int MAX_LOCAL_MEDIA_TOTAL_BYTES = 32 * 1024 * 1024;
    protected static final Duration API_TIMEOUT = Duration.ofSeconds(90);
    protected static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    /** 视频流式下载的背压预取块数，限制在途缓冲区内存占用。 */
    private static final int STREAM_PREFETCH = 4;
    /** 租约内为视频下载预留 3/4 时长，剩余 1/4 留给对象存储写入与终态发布。 */
    private static final long LEASE_SAFETY_DIVISOR = 4L;
    /** 兼容旧版 byte[] 下载方法的内存安全上限（64MB），防止大视频整块读入堆内存。 */
    private static final int MAX_IN_MEMORY_FALLBACK_BYTES = 64 * 1024 * 1024;
    /** 缺失属性配置时的默认流式下载空闲超时。 */
    private static final Duration DEFAULT_DOWNLOAD_IDLE_TIMEOUT = Duration.ofMinutes(5);
    /** 缺失属性配置时的默认流式下载总超时。 */
    private static final Duration DEFAULT_DOWNLOAD_TOTAL_TIMEOUT = Duration.ofMinutes(15);
    /** 总下载时长耗尽时的脱敏提示文案。 */
    private static final String VIDEO_DOWNLOAD_TIMEOUT_MESSAGE = "下载供应商视频超时，正在自动重试保存";

    private final VideoGenerationConfigService videoConfigs;
    private final ExternalHttpClientFactory clients;
    private final GenerationProperties properties;
    protected final ChangeSetCodec codec;
    protected final MediaStorageService mediaStorage;
    /** 可选项目仓储，用于在视频提交前按项目统一画风做防漂移兜底锁定。 */
    private ProjectRepository projectRepository;
    /** 可选实时取消状态探测器，用于在上传参考素材间隙与提交前及时中止已停止作业。 */
    private GenerationCancellationChecker cancellationChecker;

    @Autowired(required = false)
    void setProjectRepository(ProjectRepository projectRepository) {
        this.projectRepository = projectRepository;
    }

    /** 注入实时取消状态探测器。 */
    @Autowired(required = false)
    void setCancellationChecker(GenerationCancellationChecker cancellationChecker) {
        this.cancellationChecker = cancellationChecker;
    }

    /** 检查当前作业是否已被用户请求停止；若已停止则抛出内部中止信号，避免继续上传素材或发起生成。 */
    protected void checkNotCancelledBeforeSubmit(GenerationJob job) {
        if (job == null) {
            return;
        }
        boolean cancelled = Boolean.TRUE.equals(job.getCancelRequested())
                || (cancellationChecker != null && cancellationChecker.isCancellationRequested(job));
        if (cancelled) {
            log.info("Video generation aborted before upstream submission jobId={} provider={}",
                    job.getJobId(), key());
            throw new GenerationSubmissionAbortedException();
        }
    }

    /** 构造尚未提交上游即确认取消的统一提交结果。 */
    protected static GenerationSubmission cancelledBeforeSubmit() {
        return new GenerationSubmission(null, new GenerationSnapshot(GenerationJobStatus.CANCELLED, null, null, null));
    }

    /** 剥离模块标签、编译 @ 引用标记；非首尾帧驱动时按当前提交语言幂等注入项目统一画风。 */
    protected String compileVideoPrompt(GenerationJob job, String rawPrompt) {
        return compileVideoPrompt(job, rawPrompt, VideoGenerationMode.TEXT);
    }

    /**
     * 按视频驱动模式编译最终提交提示词：
     * <ul>
     *   <li>{@code KEYFRAME}（首帧/首尾帧驱动）：首尾帧像素已锁定画风、外貌与布景，不再硬拼画风与排斥词以免稀释动作信号；</li>
     *   <li>{@code REFERENCE} / {@code TEXT}：继续执行项目统一画风兜底锁定。</li>
     * </ul>
     */
    protected String compileVideoPrompt(GenerationJob job, String rawPrompt, VideoGenerationMode mode) {
        String compiled = VisualPromptFormatter.toVideoProviderPrompt(rawPrompt);
        String base = compiled.isBlank() ? rawPrompt : compiled;
        if (mode == VideoGenerationMode.KEYFRAME) {
            return base;
        }
        if (projectRepository == null || job == null || job.getProjectId() == null || job.getUserId() == null) {
            return base;
        }
        MangaProject project = projectRepository.findAccessibleById(job.getProjectId(), job.getUserId()).orElse(null);
        return ProjectArtStyleResolver.applyToVideoPrompt(base, ProjectArtStyleResolver.resolve(project));
    }

    /** 只接收已批准的视频作业。 */
    @Override
    public ChangeSetKind mediaKind() { return ChangeSetKind.VIDEO_GENERATION; }

    /** 视频返回 MP4 文件。 */
    @Override
    public GeneratedMediaFormat format() { return GeneratedMediaFormat.MP4; }

    /** 供应商未声明幂等提交。超时后由作业进入人工核对。 */
    @Override
    public boolean idempotentSubmission() { return false; }


    /** 视频产物统一通过按块流式落盘下载，避免大文件撑爆 JVM 堆内存。 */
    @Override
    public boolean supportsStreamingDownload() { return true; }

    /** 有界流式下载视频成片到临时文件：不发送 API Key、不重定向、实时校验 MP4 容器头与大小上限并计算 SHA-256。 */
    @Override
    public DownloadedMediaFile downloadToFile(GenerationJob job) {
        ResolvedAiProviderConfig config = resolve(job);
        URI uri = downloadUri(job.getResultUrl(), config.baseUrl());
        long maxBytes = resolveMaxVideoBytes();
        Duration idleTimeout = resolveIdleTimeout();
        Duration totalTimeout = resolveDownloadTimeout();
        WebClient webClient = clients.createStreamingWebClient(
                rootBaseUrl(config.baseUrl()), proxy(config).toExternalProxySettings(), idleTimeout);
        Flux<DataBuffer> bodyFlux = webClient.get().uri(uri)
                .exchangeToFlux(response -> handleDownloadResponse(job, response, maxBytes))
                .timeout(idleTimeout)
                .doOnDiscard(DataBuffer.class, DataBufferUtils::release);
        Instant deadline = Instant.now().plus(totalTimeout);
        try (BoundedMp4StreamWriter writer = BoundedMp4StreamWriter.open(maxBytes);
             Stream<DataBuffer> chunks = bodyFlux.toStream(STREAM_PREFETCH)) {
            for (Iterator<DataBuffer> iterator = chunks.iterator(); iterator.hasNext(); ) {
                writer.accept(iterator.next());
                if (Instant.now().isAfter(deadline)) {
                    throw new GenerationException(GenerationError.STORAGE, VIDEO_DOWNLOAD_TIMEOUT_MESSAGE);
                }
            }
            return writer.finish();
        } catch (GenerationException exception) {
            throw exception;
        } catch (WebClientResponseException exception) {
            int status = exception.getStatusCode().value();
            log.warn("Video download failed jobId={} httpStatus={} error={}",
                    job.getJobId(), status, GenerationError.STORAGE.code());
            throw new GenerationException(GenerationError.STORAGE, GenerationErrorFormatter.fromHttpResponse(status, ""));
        } catch (RuntimeException exception) {
            log.warn("Video download failed jobId={} exceptionType={} causeType={} error={}",
                    job.getJobId(), exception.getClass().getSimpleName(), rootCauseType(exception), GenerationError.STORAGE.code());
            throw new GenerationException(GenerationError.STORAGE, GenerationErrorFormatter.fromThrowable(exception));
        }
    }

    /** 兼容旧字节数组下载接口；内部复用流式落盘校验，仅允许中小视频读回内存并立即清理临时文件。 */
    @Override
    public byte[] download(GenerationJob job) {
        DownloadedMediaFile downloaded = downloadToFile(job);
        try {
            if (downloaded.byteSize() > MAX_IN_MEMORY_FALLBACK_BYTES) {
                throw new GenerationException(GenerationError.PROTOCOL,
                        BoundedMp4StreamWriter.sizeLimitMessage(MAX_IN_MEMORY_FALLBACK_BYTES));
            }
            return Files.readAllBytes(downloaded.path());
        } catch (IOException exception) {
            log.warn("Video temporary file read failed jobId={} exceptionType={}",
                    job.getJobId(), exception.getClass().getSimpleName());
            throw new GenerationException(GenerationError.STORAGE);
        } finally {
            deleteTempFileQuietly(downloaded.path());
        }
    }

    /** 校验视频下载响应状态与 Content-Length，对非 2xx 或超限响应立即释放响应体并中止传输。 */
    private Flux<DataBuffer> handleDownloadResponse(GenerationJob job, ClientResponse response, long maxBytes) {
        if (!response.statusCode().is2xxSuccessful()) {
            int status = response.statusCode().value();
            log.warn("Video download failed jobId={} httpStatus={} error={}",
                    job.getJobId(), status, GenerationError.STORAGE.code());
            return response.releaseBody().thenMany(Flux.error(new GenerationException(
                    GenerationError.STORAGE, GenerationErrorFormatter.fromHttpResponse(status, ""))));
        }
        long contentLength = response.headers().contentLength().orElse(-1L);
        if (contentLength > maxBytes) {
            log.warn("Video download rejected by content-length jobId={} contentLength={} maxBytes={}",
                    job.getJobId(), contentLength, maxBytes);
            return response.releaseBody().thenMany(Flux.error(new GenerationException(
                    GenerationError.PROTOCOL, BoundedMp4StreamWriter.sizeLimitMessage(maxBytes))));
        }
        return response.bodyToFlux(DataBuffer.class);
    }

    /** 解析单段视频允许流式落盘的最大字节数。 */
    private long resolveMaxVideoBytes() {
        return properties == null ? GenerationProperties.DEFAULT_MAX_VIDEO_BYTES : properties.maxVideoBytes();
    }

    /** 解析单个数据块之间允许的最长静默等待时间。 */
    private Duration resolveIdleTimeout() {
        return properties == null ? DEFAULT_DOWNLOAD_IDLE_TIMEOUT : properties.httpTimeout();
    }

    /** 解析整段视频下载的总时限，确保既能支撑大视频传输又不超出 worker 租约边界。 */
    private Duration resolveDownloadTimeout() {
        if (properties == null) {
            return DEFAULT_DOWNLOAD_TOTAL_TIMEOUT;
        }
        Duration lease = properties.lease();
        Duration leaseBudget = lease.minus(lease.dividedBy(LEASE_SAFETY_DIVISOR));
        Duration httpTimeout = properties.httpTimeout();
        return leaseBudget.compareTo(httpTimeout) > 0 ? leaseBudget : httpTimeout;
    }

    /** 静默清理流式下载产生的临时文件。 */
    private void deleteTempFileQuietly(Path path) {
        if (path == null) {
            return;
        }
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            log.warn("Video temporary file cleanup deferred exceptionType={}", exception.getClass().getSimpleName());
        }
    }

    protected URI downloadUri(String value, String baseUrl) { return resultUri(value); }

    /** 校验视频结果下载地址为合法的 HTTP/HTTPS 地址（不含凭据和锚点），下载后继续校验 MP4 容器头。 */
    static URI resultUri(String value) {
        if (value == null || value.isBlank() || value.length() > 4096) {
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        try {
            URI uri = URI.create(value.strip());
            boolean supportedScheme = "http".equalsIgnoreCase(uri.getScheme())
                    || "https".equalsIgnoreCase(uri.getScheme());
            if (supportedScheme && uri.getHost() != null && !uri.getHost().isBlank()
                    && uri.getRawUserInfo() == null && uri.getRawFragment() == null) {
                return uri;
            }
            log.warn("Video result URL rejected scheme={} hostPresent={} port={}",
                    uri.getScheme(), uri.getHost() != null && !uri.getHost().isBlank(), uri.getPort());
        } catch (IllegalArgumentException exception) {
            log.warn("Video result URL malformed exceptionType={}", exception.getClass().getSimpleName());
            throw new GenerationException(GenerationError.PROTOCOL);
        }
        throw new GenerationException(GenerationError.PROTOCOL);
    }

    /** 校验供应商端点未变，凭据允许正常轮换。 */
    protected ResolvedAiProviderConfig resolve(GenerationJob job) {
        try {
            var resolved = videoConfigs.resolve(job.getConfigId(), job.getUserId());
            if (VideoGenerationConfigService.route(resolved.providerType()) == key()
                    && GenerationConfigSnapshot.from(resolved).equals(codec.read(job.getConfigSnapshotJson(),
                    GenerationConfigSnapshot.class))) return resolved;
        } catch (RuntimeException exception) {
            throw new GenerationException(GenerationError.AUTHENTICATION);
        }
        throw new GenerationException(GenerationError.AUTHENTICATION);
    }

    protected abstract String rootBaseUrl(String address);

    /** 使用当前配置对应的网关地址发送认证请求，不向媒体下载传递认证头。 */
    protected WebClient client(ResolvedAiProviderConfig config) {
        return clients.createBoundedWebClient(rootBaseUrl(config.baseUrl()),
                        proxy(config).toExternalProxySettings(), API_TIMEOUT, RESPONSE_LIMIT)
                .mutate().defaultHeaders(headers -> headers.setBearerAuth(config.apiKey())).build();
    }

    /** 复用该用户保存的出站代理配置。 */
    private AiProviderProxySettings proxy(ResolvedAiProviderConfig config) {
        return new AiProviderProxySettings(config.proxyType(), config.proxyHost(),
                Objects.requireNonNullElse(config.proxyPort(), 0), config.proxyUsername(), config.proxyPassword());
    }

    /** 提交或查询失败时提取脱敏后的供应商原因，不再静默吞掉具体错误。 */
    protected <T> T exchange(WebClient.RequestHeadersSpec<?> request, String jobId, boolean submitting, Class<T> type) {
        String action = submitting ? "submit" : "query";
        GenerationError fallback = submitting ? GenerationError.SUBMISSION_UNKNOWN : GenerationError.TRANSIENT;
        try {
            T value = request.exchangeToMono(response -> {
                int status = response.statusCode().value();
                if (response.statusCode().is2xxSuccessful()) return response.bodyToMono(type);
                GenerationError error = switch (status) {
                    case 401, 403 -> GenerationError.AUTHENTICATION;
                    case 429 -> GenerationError.RATE_LIMIT;
                    case 400, 404, 422 -> submitting ? GenerationError.REJECTED : fallback;
                    default -> fallback;
                };
                log.warn("Video {} failed jobId={} httpStatus={} error={}", action, jobId, status, error.code());
                return response.bodyToMono(String.class)
                        .defaultIfEmpty("")
                        .onErrorReturn("")
                        .flatMap(body -> Mono.error(new GenerationException(error,
                                GenerationErrorFormatter.fromHttpResponse(status, body))));
            }).block(API_TIMEOUT);
            if (value != null) return value;
        } catch (GenerationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            log.warn("Video {} failed jobId={} exceptionType={} causeType={} error={}",
                    action, jobId, exception.getClass().getSimpleName(), rootCauseType(exception), fallback.code());
            throw new GenerationException(fallback, GenerationErrorFormatter.fromThrowable(exception));
        }
        log.warn("Video {} returned empty body jobId={} error={}", action, jobId, fallback.code());
        throw new GenerationException(fallback, "供应商返回空响应，未收到有效任务结果");
    }

    private static String rootCauseType(Throwable failure) {
        Throwable current = failure;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getClass().getSimpleName();
    }

    /** 按原始顺序解析参考素材列表，并在逐个读取前复核取消状态。 */
    protected List<String> resolveMediaList(GenerationJob job, List<String> references, long userId, boolean audio, int[] remainingLocalBytes) {
        if (references == null || references.isEmpty()) {
            return null;
        }
        List<String> resolved = new ArrayList<>(references.size());
        for (String reference : references) {
            checkNotCancelledBeforeSubmit(job);
            String item = resolveMediaInput(job, reference, userId, audio, remainingLocalBytes);
            if (item != null) {
                resolved.add(item);
            }
        }
        return resolved.isEmpty() ? null : List.copyOf(resolved);
    }

    /** 解析单个参考素材并在读取前复核取消状态。 */
    protected String resolveMediaInput(GenerationJob job, String reference, long userId, boolean audio, int[] remainingLocalBytes) {
        checkNotCancelledBeforeSubmit(job);
        return resolveMediaInput(reference, userId, audio, remainingLocalBytes);
    }

    protected List<String> resolveMediaList(List<String> references, long userId, boolean audio, int[] remainingLocalBytes) {
        return resolveMediaList(null, references, userId, audio, remainingLocalBytes);
    }

    protected String resolveMediaInput(String reference, long userId, boolean audio, int[] remainingLocalBytes) {
        if (reference == null || reference.isBlank()) {
            return null;
        }
        int perFileCap = audio ? MAX_LOCAL_AUDIO_BYTES : MAX_LOCAL_IMAGE_BYTES;
        int limit = Math.min(perFileCap, remainingLocalBytes[0]);
        if (limit <= 0) {
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    "本次视频提交的本地参考素材总大小超限（上限 32MB），请精简后重试");
        }
        if (mediaStorage == null) {
            if (reference.startsWith("/")) {
                throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE, "参考素材存储服务不可用");
            }
            return reference;
        }
        try {
            var resolved = mediaStorage.resolveExternalMediaForProvider(reference, userId, audio, limit);
            remainingLocalBytes[0] -= resolved.localBytes();
            if (remainingLocalBytes[0] < 0) {
                throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                        "本次视频提交的本地参考素材总大小超限（上限 32MB），请精简后重试");
            }
            return resolved.value();
        } catch (GenerationException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            log.warn("Video reference media unavailable audio={} exceptionType={}",
                    audio, exception.getClass().getSimpleName());
            throw new GenerationException(GenerationError.REFERENCE_UNAVAILABLE,
                    audio ? "参考音频无法读取或超过大小限制，请重新上传后重试" : "参考图片无法读取或超过大小限制，请重新选择后重试");
        }
    }

}
