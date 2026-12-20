package com.manga.agent.generation;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;
import java.time.Duration;
import java.util.Objects;
/** 外部媒体生成的执行容量、时限与回调参数。 */
@Validated
@ConfigurationProperties("manga.creative.generation")
public record GenerationProperties(
    /** 媒体 worker 线程数，避免长图片请求挤占 Agent 和消息投影线程。 */ @Min(1) @Max(32) @DefaultValue("8") int workerThreads,
    /** 媒体 worker 等待队列；满时由 Job 扫描补偿。 */ @Min(1) @Max(1000) @DefaultValue("40") int workerQueueCapacity,
    /** 每批补偿数量。 */ @Min(1) @Max(100) @DefaultValue("20") int batchSize,
    /** 单供应商在途/未知作业上限。 */ @Min(1) @DefaultValue("8") int providerConcurrency,
    /** 单用户在同一供应商的在途/未知作业上限。 */ @Min(1) @DefaultValue("6") int userConcurrency,
    /** worker 执行权有效期，须超过网络超时的三倍。 */ @NotNull @DefaultValue("20m") Duration lease,
    /** 正常状态查询间隔。 */ @NotNull @DefaultValue("10s") Duration pollInterval,
    /** 网络故障最大退避。 */ @NotNull @DefaultValue("5m") Duration maxBackoff,
    /** 作业监测最长时间。 */ @NotNull @DefaultValue("24h") Duration maxAge,
    /** Fake 从提交到完成的持续时间。 */ @NotNull @DefaultValue("15s") Duration fakeDuration,
    /** 单张图片等有界内存媒体的最大字节数，单位字节。 */ @Min(MIN_ALLOWED_MEDIA_BYTES) @Max(MAX_ALLOWED_MEDIA_BYTES) @DefaultValue("20971520") int maxMediaBytes,
    /** 单段视频流式落盘的最大字节数，默认 1GB，单位字节。 */ @Min(MIN_ALLOWED_MEDIA_BYTES) @Max(MAX_ALLOWED_VIDEO_BYTES) @DefaultValue("1073741824") long maxVideoBytes,
    /** 图片供应商调用超时，独立于短请求探活超时。 */ @NotNull @DefaultValue("5m") Duration httpTimeout,
    /** 平台异步回调中继 HMAC 密钥；空字符串表示关闭，与 OpenAI Webhook 协议无关。 */ @DefaultValue("") String callbackSecret,
    /** 允许中继回调时钟偏移，防止签名长期重放。 */ @NotNull @DefaultValue("5m") Duration callbackClockSkew
) {
    /** 媒体下载体积下限（1KB）。 */
    public static final int MIN_ALLOWED_MEDIA_BYTES = 1024;
    /** 内存缓冲图片体积上限（32MB）。 */
    public static final int MAX_ALLOWED_MEDIA_BYTES = 33_554_432;
    /** 单张图片默认体积上限（20MB）。 */
    public static final int DEFAULT_MAX_MEDIA_BYTES = 20_971_520;
    /** 单段视频默认流式下载上限（1GB）。 */
    public static final long DEFAULT_MAX_VIDEO_BYTES = 1024L * 1024L * 1024L;
    /** 单段视频可配置的最大体积上限（2GB）。 */
    public static final long MAX_ALLOWED_VIDEO_BYTES = 2L * 1024L * 1024L * 1024L;

    /** Spring Boot 属性绑定使用的全参数构造器，未配置回调密钥时关闭签名回调。 */
    @ConstructorBinding
    public GenerationProperties {
        callbackSecret = Objects.requireNonNullElse(callbackSecret, "");
    }

    /** 兼容旧版 14 参数构造调用，视频体积上限默认取 1GB。 */
    public GenerationProperties(int workerThreads, int workerQueueCapacity, int batchSize,
            int providerConcurrency, int userConcurrency, Duration lease, Duration pollInterval,
            Duration maxBackoff, Duration maxAge, Duration fakeDuration, int maxMediaBytes,
            Duration httpTimeout, String callbackSecret, Duration callbackClockSkew) {
        this(workerThreads, workerQueueCapacity, batchSize, providerConcurrency, userConcurrency,
                lease, pollInterval, maxBackoff, maxAge, fakeDuration, maxMediaBytes,
                DEFAULT_MAX_VIDEO_BYTES, httpTimeout, callbackSecret, callbackClockSkew);
    }

    /** 校验 worker 时限与回调参数。 */
    @AssertTrue
    public boolean isValid() {
        return lease.compareTo(httpTimeout.multipliedBy(3)) > 0 && pollInterval.toMillis() > 0
            && maxBackoff.compareTo(pollInterval)>=0 && maxAge.compareTo(pollInterval)>0
            && httpTimeout.toMillis() > 0 && fakeDuration.toMillis() > 0
            && callbackClockSkew.toSeconds() > 0
            && (callbackSecret.isBlank() || callbackSecret.length() >= 32);
    }

    /** 配置摘要不能打印回调密钥。 */
    @Override
    public String toString() {
        return "GenerationProperties[workerThreads=" + workerThreads
                + ", maxMediaBytes=" + maxMediaBytes
                + ", maxVideoBytes=" + maxVideoBytes
                + ", callbackEnabled=" + !callbackSecret.isBlank() + "]";
    }
}
