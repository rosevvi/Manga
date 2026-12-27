package com.manga.agent.execution;

import com.manga.agent.config.CreativeDispatchPoolConfiguration;
import com.manga.agent.config.CreativeDispatchPoolProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeStepType;
import com.manga.common.constant.AsyncConstants;
import com.manga.common.logging.MdcTaskDecorator;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** 验证调度线程池配置和异常提交的执行权检查。 */
class CreativeStepDispatcherTests {

    @Test
    void lateWorkerCannotUseNewEpochToFailStep() {
        var claims = mock(CreativeStepClaimService.class);
        var registry = mock(CreativeStepExecutorRegistry.class);
        var lifecycle = mock(CreativeStepLifecycleService.class);
        var executor = mock(CreativeStepExecutor.class);
        var original = new ClaimedCreativeStep("step", "run", CreativeStepType.AGENT_INVOCATION, "same-process", 1L,
                "{}", 1L, null, null, LocalDateTime.now().plusMinutes(10), AgentPermissionPolicy.READ_ONLY, "{}", "hash", "session");
        when(claims.claim("step", 1L)).thenReturn(Optional.of(original));
        when(registry.require(original.stepType())).thenReturn(executor);
        RuntimeException failure = new RuntimeException("test-late-worker");
        doThrow(failure).when(executor).execute(original);
        var dispatcher = new CreativeStepDispatcher(claims, registry, lifecycle, Runnable::run);
        dispatcher.dispatchAsync("step", 1L);
        verify(lifecycle).fail(original, failure);
        verify(claims).claim("step", 1L);
        verifyNoMoreInteractions(claims);
    }

    @Test
    void shouldBindDispatchPoolPropertiesAndCreateExecutorInSpringContext() {
        new ApplicationContextRunner()
                .withUserConfiguration(PoolBindingTestConfig.class, CreativeDispatchPoolConfiguration.class, MdcTaskDecorator.class)
                .withPropertyValues(
                        "manga.creative.dispatch-pool.core-pool-size=3",
                        "manga.creative.dispatch-pool.max-pool-size=6")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    CreativeDispatchPoolProperties props = context.getBean(CreativeDispatchPoolProperties.class);
                    assertThat(props.corePoolSize()).isEqualTo(3);
                    assertThat(props.maxPoolSize()).isEqualTo(6);

                    ThreadPoolTaskExecutor mainExecutor = context.getBean(
                            AsyncConstants.MANGA_CREATIVE_TASK_EXECUTOR, ThreadPoolTaskExecutor.class);
                    assertThat(mainExecutor.getThreadNamePrefix()).isEqualTo(AsyncConstants.CREATIVE_THREAD_PREFIX);
                    assertThat(mainExecutor.getThreadPoolExecutor().allowsCoreThreadTimeOut()).isTrue();
                });
    }

    /** 仅用于验证独立线程池配置属性与 Bean 装配的最小测试配置。 */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(CreativeDispatchPoolProperties.class)
    static class PoolBindingTestConfig {
    }
}
