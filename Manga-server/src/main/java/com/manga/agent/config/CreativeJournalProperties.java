package com.manga.agent.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.Objects;

/** 独立配置创作事件缓冲、分通道合并窗口和数据库写入调度资源，不占用通用业务队列。 */
@Validated
@ConfigurationProperties(prefix = "manga.creative.journal")
public record CreativeJournalProperties(
        /** 每个 Step 可预取的合并事件数；每项为一段正文或一个公开执行事件。 */
        @DefaultValue("4096") @Min(1) int eventQueueCapacity,
        /** Journal 专用 Scheduler 允许创建的最大底层线程数。 */
        @DefaultValue("16") @Min(1) int maxThreads,
        /** 每个底层线程允许排队的调度任务数，与单 Step 事件缓冲分开限制。 */
        @DefaultValue("2048") @Min(1) int schedulerQueueCapacity,
        /** 公开正文通道的合并等待上限，兼顾流式打字体验与事务频率。 */
        @DefaultValue("200ms") @NotNull Duration contentFlushInterval,
        /** 公开正文通道达到此 UTF-8 字节数即提前冲刷。 */
        @DefaultValue("1024") @Min(64) int contentMaxBytes,
        /** 思考过程通道的合并等待上限，避免高频小碎片事务拖慢远程库写入。 */
        @DefaultValue("1200ms") @NotNull Duration reasoningFlushInterval,
        /** 思考过程通道达到此 UTF-8 字节数即提前冲刷。 */
        @DefaultValue("4096") @Min(256) int reasoningMaxBytes
) {
    /** 公开正文通道默认合并等待时长。 */
    public static final Duration DEFAULT_CONTENT_FLUSH_INTERVAL = Duration.ofMillis(200);
    /** 公开正文通道默认单次冲刷 UTF-8 字节阈值。 */
    public static final int DEFAULT_CONTENT_MAX_BYTES = 1024;
    /** 思考过程通道默认合并等待时长。 */
    public static final Duration DEFAULT_REASONING_FLUSH_INTERVAL = Duration.ofMillis(1200);
    /** 思考过程通道默认单次冲刷 UTF-8 字节阈值。 */
    public static final int DEFAULT_REASONING_MAX_BYTES = 4096;

    /** 显式标注规范构造为 Spring Boot 配置绑定入口。 */
    @ConstructorBinding
    public CreativeJournalProperties {
    }

    /** 兼容仅指定队列与线程参数的旧构造调用，分通道合并窗口沿用平台默认值。 */
    public CreativeJournalProperties(int eventQueueCapacity, int maxThreads, int schedulerQueueCapacity) {
        this(eventQueueCapacity, maxThreads, schedulerQueueCapacity,
                DEFAULT_CONTENT_FLUSH_INTERVAL, DEFAULT_CONTENT_MAX_BYTES,
                DEFAULT_REASONING_FLUSH_INTERVAL, DEFAULT_REASONING_MAX_BYTES);
    }

    /** 校验正文与思考过程通道的合并等待时长均为正数。 */
    @AssertTrue
    public boolean isFlushIntervalValid() {
        return Objects.nonNull(contentFlushInterval)
                && !contentFlushInterval.isNegative()
                && !contentFlushInterval.isZero()
                && Objects.nonNull(reasoningFlushInterval)
                && !reasoningFlushInterval.isNegative()
                && !reasoningFlushInterval.isZero();
    }
}
