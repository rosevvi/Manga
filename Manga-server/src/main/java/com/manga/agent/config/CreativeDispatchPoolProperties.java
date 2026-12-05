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

/**
 * 模型步骤与提示词草稿任务使用的独立有界线程池配置，避免主助手同步等待草稿时与子任务争抢同一线程池。
 */
@Validated
@ConfigurationProperties(prefix = "manga.creative.dispatch-pool")
public record CreativeDispatchPoolProperties(
        /** 主创作步骤常驻调度线程数。 */ @DefaultValue("4") @Min(1) int corePoolSize,
        /** 主创作步骤执行线程上限，需结合模型并发与 Kernel 容量调整。 */ @DefaultValue("8") @Min(1) int maxPoolSize,
        /** 主创作步骤有界任务队列长度，超过后拒绝，由 Outbox 补投。 */ @DefaultValue("128") @Min(1) int queueCapacity,
        /** 应用关闭时等待已执行任务释放资源的最长时间。 */ @DefaultValue("30s") @NotNull Duration awaitTermination,
        /** 提示词草稿与互译专用隔离线程池常驻线程数。 */ @DefaultValue("2") @Min(1) int promptDraftCorePoolSize,
        /** 提示词草稿与互译专用隔离线程池最大线程数。 */ @DefaultValue("8") @Min(1) int promptDraftMaxPoolSize,
        /** 提示词草稿与互译专用隔离线程池有界队列长度。 */ @DefaultValue("128") @Min(1) int promptDraftQueueCapacity
) {
    /** 提示词草稿线程池默认常驻线程数。 */
    public static final int DEFAULT_PROMPT_DRAFT_CORE_POOL_SIZE = 2;
    /** 提示词草稿线程池默认最大线程数。 */
    public static final int DEFAULT_PROMPT_DRAFT_MAX_POOL_SIZE = 8;
    /** 提示词草稿线程池默认队列容量。 */
    public static final int DEFAULT_PROMPT_DRAFT_QUEUE_CAPACITY = 128;

    /** 显式标注全参规范构造为 Spring Boot 配置绑定入口，避免多构造重载时绑定歧义。 */
    @ConstructorBinding
    public CreativeDispatchPoolProperties {
    }

    /** 兼容仅配置主创作线程池参数的旧构造调用。 */
    public CreativeDispatchPoolProperties(
            int corePoolSize,
            int maxPoolSize,
            int queueCapacity,
            Duration awaitTermination) {
        this(corePoolSize, maxPoolSize, queueCapacity, awaitTermination,
                DEFAULT_PROMPT_DRAFT_CORE_POOL_SIZE,
                DEFAULT_PROMPT_DRAFT_MAX_POOL_SIZE,
                DEFAULT_PROMPT_DRAFT_QUEUE_CAPACITY);
    }

    /** 拒绝无法启动的线程池尺寸或非正关闭等待时长。 */
    @AssertTrue
    public boolean isConfigurationValid() {
        return maxPoolSize >= corePoolSize
                && promptDraftMaxPoolSize >= promptDraftCorePoolSize
                && Objects.nonNull(awaitTermination)
                && !awaitTermination.isNegative()
                && !awaitTermination.isZero();
    }
}
