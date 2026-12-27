package com.manga.agent.execution;

import com.manga.agent.config.CreativeDispatchPoolConfiguration;
import com.manga.agent.config.CreativeDispatchPoolProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeStepType;
import com.manga.common.constant.AsyncConstants;
import com.manga.common.logging.MdcTaskDecorator;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

/** 验证异常提交围栏与提示词草稿独立线程池隔离路由。 */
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
        var dispatcher = new CreativeStepDispatcher(claims, registry, lifecycle, Runnable::run,
                Runnable::run, mock(CreativeStepRepository.class), mock(CreativeRunRepository.class));
        dispatcher.dispatchAsync("step", 1L);
        verify(lifecycle).fail(original, failure);
        verify(claims).claim("step", 1L);
        verifyNoMoreInteractions(claims);
    }

    @Test
    void shouldRoutePromptDraftToIsolatedPoolAndOtherOperationsToMainCreativePool() {
        var claims = mock(CreativeStepClaimService.class);
        var registry = mock(CreativeStepExecutorRegistry.class);
        var lifecycle = mock(CreativeStepLifecycleService.class);
        var stepRepository = mock(CreativeStepRepository.class);
        var runRepository = mock(CreativeRunRepository.class);
        when(claims.claim("step-draft", 1L)).thenReturn(Optional.empty());
        when(claims.claim("step-chat", 1L)).thenReturn(Optional.empty());

        AtomicInteger mainPoolRuns = new AtomicInteger();
        AtomicInteger promptDraftPoolRuns = new AtomicInteger();
        Executor mainPool = task -> {
            mainPoolRuns.incrementAndGet();
            task.run();
        };
        Executor promptDraftPool = task -> {
            promptDraftPoolRuns.incrementAndGet();
            task.run();
        };

        var dispatcher = new CreativeStepDispatcher(
                claims, registry, lifecycle, mainPool, promptDraftPool, stepRepository, runRepository);

        dispatcher.dispatchAsync("step-draft", 1L, CreativeOperationType.GENERATE_PROMPT_DRAFT);
        assertThat(promptDraftPoolRuns.get()).isEqualTo(1);
        assertThat(mainPoolRuns.get()).isZero();

        dispatcher.dispatchAsync("step-chat", 1L, CreativeOperationType.ASSISTANT_CHAT);
        assertThat(mainPoolRuns.get()).isEqualTo(1);
        assertThat(promptDraftPoolRuns.get()).isEqualTo(1);
    }

    @Test
    void shouldResolveOperationTypeAndRoutePromptDraftToIsolatedPoolOnRecoveryDispatch() {
        var claims = mock(CreativeStepClaimService.class);
        var registry = mock(CreativeStepExecutorRegistry.class);
        var lifecycle = mock(CreativeStepLifecycleService.class);
        var stepRepository = mock(CreativeStepRepository.class);
        var runRepository = mock(CreativeRunRepository.class);
        when(stepRepository.findByStepId("step-outbox-draft"))
                .thenReturn(Optional.of(CreativeStep.builder().stepId("step-outbox-draft").runId("run-draft").build()));
        when(runRepository.findByRunId("run-draft"))
                .thenReturn(Optional.of(CreativeRun.builder()
                        .runId("run-draft")
                        .operationType(CreativeOperationType.GENERATE_PROMPT_DRAFT)
                        .build()));
        when(claims.claim("step-outbox-draft", 2L)).thenReturn(Optional.empty());

        AtomicInteger mainPoolRuns = new AtomicInteger();
        AtomicInteger promptDraftPoolRuns = new AtomicInteger();
        Executor mainPool = task -> {
            mainPoolRuns.incrementAndGet();
            task.run();
        };
        Executor promptDraftPool = task -> {
            promptDraftPoolRuns.incrementAndGet();
            task.run();
        };

        var dispatcher = new CreativeStepDispatcher(
                claims, registry, lifecycle, mainPool, promptDraftPool, stepRepository, runRepository);

        dispatcher.dispatchAsync("step-outbox-draft", 2L);

        assertThat(promptDraftPoolRuns.get()).isEqualTo(1);
        assertThat(mainPoolRuns.get()).isZero();
        verify(claims).claim("step-outbox-draft", 2L);
    }

    @Test
    void shouldBindDispatchPoolPropertiesAndCreateIsolatedExecutorBeansInSpringContext() {
        new ApplicationContextRunner()
                .withUserConfiguration(PoolBindingTestConfig.class, CreativeDispatchPoolConfiguration.class, MdcTaskDecorator.class)
                .withPropertyValues(
                        "manga.creative.dispatch-pool.core-pool-size=3",
                        "manga.creative.dispatch-pool.max-pool-size=6",
                        "manga.creative.dispatch-pool.prompt-draft-core-pool-size=2",
                        "manga.creative.dispatch-pool.prompt-draft-max-pool-size=5",
                        "manga.creative.dispatch-pool.prompt-draft-queue-capacity=64")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    CreativeDispatchPoolProperties props = context.getBean(CreativeDispatchPoolProperties.class);
                    assertThat(props.corePoolSize()).isEqualTo(3);
                    assertThat(props.maxPoolSize()).isEqualTo(6);
                    assertThat(props.promptDraftCorePoolSize()).isEqualTo(2);
                    assertThat(props.promptDraftMaxPoolSize()).isEqualTo(5);
                    assertThat(props.promptDraftQueueCapacity()).isEqualTo(64);

                    ThreadPoolTaskExecutor mainExecutor = context.getBean(
                            AsyncConstants.MANGA_CREATIVE_TASK_EXECUTOR, ThreadPoolTaskExecutor.class);
                    ThreadPoolTaskExecutor draftExecutor = context.getBean(
                            AsyncConstants.MANGA_PROMPT_DRAFT_TASK_EXECUTOR, ThreadPoolTaskExecutor.class);
                    assertThat(mainExecutor).isNotSameAs(draftExecutor);
                    assertThat(mainExecutor.getThreadNamePrefix()).isEqualTo(AsyncConstants.CREATIVE_THREAD_PREFIX);
                    assertThat(draftExecutor.getThreadNamePrefix()).isEqualTo(AsyncConstants.PROMPT_DRAFT_THREAD_PREFIX);
                    assertThat(draftExecutor.getCorePoolSize()).isEqualTo(2);
                    assertThat(draftExecutor.getMaxPoolSize()).isEqualTo(5);
                    assertThat(mainExecutor.getThreadPoolExecutor().allowsCoreThreadTimeOut()).isTrue();
                    assertThat(draftExecutor.getThreadPoolExecutor().allowsCoreThreadTimeOut()).isTrue();
                });
    }

    /** 仅用于验证独立线程池配置属性与 Bean 装配的最小测试配置。 */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(CreativeDispatchPoolProperties.class)
    static class PoolBindingTestConfig {
    }
}
