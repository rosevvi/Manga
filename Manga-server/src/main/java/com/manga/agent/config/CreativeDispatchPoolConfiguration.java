package com.manga.agent.config;

import com.manga.common.constant.AsyncConstants;
import com.manga.common.logging.MdcTaskDecorator;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.ThreadPoolExecutor;

/**
 * 创作执行资源隔离；拒绝时交给 Outbox，不在提交回调线程内执行模型。
 * 主创作步骤与提示词草稿步骤拆分独立线程池，避免主助手并发同步等待草稿时引发同池线程饥饿。
 */
@Configuration
@RequiredArgsConstructor
public class CreativeDispatchPoolConfiguration {

    /** 线程池容量与关闭等待配置。 */
    private final CreativeDispatchPoolProperties properties;
    /** 跨线程传播链路追踪 MDC 的任务装饰器。 */
    private final MdcTaskDecorator decorator;

    /** 创建主创作步骤使用的有界线程池，队列饱和明确拒绝，禁止 CallerRuns。 */
    @Bean(name = AsyncConstants.MANGA_CREATIVE_TASK_EXECUTOR)
    public ThreadPoolTaskExecutor creativeTaskExecutor() {
        return buildExecutor(
                properties.corePoolSize(),
                properties.maxPoolSize(),
                properties.queueCapacity(),
                AsyncConstants.CREATIVE_THREAD_PREFIX);
    }

    /** 创建提示词草稿与资产深化任务使用的隔离有界线程池，与主助手对话线程完全解耦。 */
    @Bean(name = AsyncConstants.MANGA_PROMPT_DRAFT_TASK_EXECUTOR)
    public ThreadPoolTaskExecutor promptDraftTaskExecutor() {
        return buildExecutor(
                properties.promptDraftCorePoolSize(),
                properties.promptDraftMaxPoolSize(),
                properties.promptDraftQueueCapacity(),
                AsyncConstants.PROMPT_DRAFT_THREAD_PREFIX);
    }

    /** 按统一治理策略构造带 MDC 透传与优雅停机保护的有界线程池。 */
    private ThreadPoolTaskExecutor buildExecutor(
            int corePoolSize,
            int maxPoolSize,
            int queueCapacity,
            String threadNamePrefix) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(corePoolSize);
        executor.setMaxPoolSize(maxPoolSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setKeepAliveSeconds(Math.toIntExact(properties.keepAlive().toSeconds()));
        executor.setAllowCoreThreadTimeOut(true);
        executor.setTaskDecorator(decorator);
        executor.setThreadNamePrefix(threadNamePrefix);
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(Math.toIntExact(properties.awaitTermination().toSeconds()));
        return executor;
    }
}
