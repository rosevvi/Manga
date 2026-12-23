package com.manga.agent.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.config.CreativeExecutionProperties;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.domain.CreativeStepType;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import com.manga.common.enums.ModelCallTimeout;
import com.manga.common.enums.NarrativeRealityMode;
import com.manga.dto.ResolvedAiProviderConfig;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneView;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AutoDirectChapterRequest;
import com.manga.entity.ProjectScriptChapter;
import com.manga.service.StoryboardAutoDirectingService;
import com.manga.service.StoryboardAutoDirectingService.AutoDirectingContext;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.TaskScheduler;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证 V2 AI 自动拆场异步执行器的正常落库与取消中止行为。
 */
class AutoDirectChapterStepExecutorTests {

    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();

    @Test
    @SuppressWarnings("unchecked")
    void executesOutsideTransactionAndPersistsInsideFence() throws Exception {
        StoryboardAutoDirectingService autoDirecting = mock(StoryboardAutoDirectingService.class);
        CreativeStepLifecycleService lifecycle = mock(CreativeStepLifecycleService.class);
        TaskScheduler scheduler = mock(TaskScheduler.class);
        ScheduledFuture<Object> future = mock(ScheduledFuture.class);
        when(scheduler.scheduleAtFixedRate(any(Runnable.class), any(Instant.class), any(Duration.class)))
                .thenReturn((ScheduledFuture) future);

        ProjectScriptChapter chapter = new ProjectScriptChapter();
        chapter.setId(10L);
        chapter.setTitle("第1章 初入");
        ResolvedAiProviderConfig config = new ResolvedAiProviderConfig(
                1L, AiProviderType.OPENAI_COMPATIBLE, "https://example.com/v1", "test-model", "sk-test",
                AiProxyType.NONE, null, null, null, null, ModelCallTimeout.MINUTES_5);
        AutoDirectingContext ctx = new AutoDirectingContext(3L, 1L, chapter, List.of(), config, null);

        when(autoDirecting.prepareContext(eq(3L), eq(1L), any(AutoDirectChapterRequest.class))).thenReturn(ctx);
        when(autoDirecting.invokeDirectorModel(eq(ctx), any())).thenReturn("{\"scenes\":[]}");
        when(lifecycle.appendDelta(any(), anyString())).thenReturn(true);
        when(lifecycle.canContinue(any())).thenReturn(true);
        when(autoDirecting.persistStructuredDirectingJson(eq(3L), eq(10L), eq(1L), anyString(), eq("{\"scenes\":[]}"), eq(List.of())))
                .thenReturn(List.of(new SceneView(
                        100L, 3L, 10L, null, null, 1, "SCENE-001", "索诀噩梦",
                        NarrativeRealityMode.HALLUCINATION, null, null, null, null, null, null, 1,
                        List.of(), List.of(), List.of(), null, null)));
        when(lifecycle.completeWithFence(any(), any())).thenAnswer(invocation -> {
            Supplier<String> supplier = invocation.getArgument(1);
            String output = supplier.get();
            assertThat(output).contains("\"sceneCount\":1", "索诀噩梦");
            return true;
        });

        CreativeExecutionProperties props = new CreativeExecutionProperties(
                Duration.ofSeconds(30), Duration.ofSeconds(10), Duration.ofSeconds(1),
                Duration.ofSeconds(10), Duration.ofMillis(100), 10);
        AutoDirectChapterStepExecutor executor = new AutoDirectChapterStepExecutor(
                autoDirecting, lifecycle, props, scheduler, objectMapper);

        CreativeStepInput stepInput = new CreativeStepInput(
                "{\"chapterId\":10}",
                CreativeOperationType.AUTO_DIRECT_CHAPTER,
                new CreativeResourceReference(CreativeResourceType.CHAPTER, 10L));
        ClaimedCreativeStep claim = new ClaimedCreativeStep(
                "step-1", "run-1", CreativeStepType.AUTO_DIRECT_CHAPTER,
                "inst-1", 1L, objectMapper.writeValueAsString(stepInput),
                1L, 3L, null, LocalDateTime.now().plusMinutes(30),
                AgentPermissionPolicy.PROPOSE_CHANGES, null, null, null);

        executor.execute(claim);

        verify(lifecycle).appendDelta(eq(claim), contains("开始为《第1章 初入》"));
        verify(lifecycle).appendDelta(eq(claim), contains("已完成《第1章 初入》"));
        verify(lifecycle).appendDelta(eq(claim), contains("SCENE-001 索诀噩梦"));
        verify(lifecycle).completeWithFence(eq(claim), any());
        verify(future).cancel(false);
    }

    @Test
    @SuppressWarnings("unchecked")
    void abortsWithoutPersistingWhenCancelledDuringModelCall() throws Exception {
        StoryboardAutoDirectingService autoDirecting = mock(StoryboardAutoDirectingService.class);
        CreativeStepLifecycleService lifecycle = mock(CreativeStepLifecycleService.class);
        TaskScheduler scheduler = mock(TaskScheduler.class);
        ScheduledFuture<Object> future = mock(ScheduledFuture.class);
        when(scheduler.scheduleAtFixedRate(any(Runnable.class), any(Instant.class), any(Duration.class)))
                .thenReturn((ScheduledFuture) future);

        ProjectScriptChapter chapter = new ProjectScriptChapter();
        chapter.setId(10L);
        chapter.setTitle("第1章 初入");
        ResolvedAiProviderConfig config = new ResolvedAiProviderConfig(
                1L, AiProviderType.OPENAI_COMPATIBLE, "https://example.com/v1", "test-model", "sk-test",
                AiProxyType.NONE, null, null, null, null, ModelCallTimeout.MINUTES_5);
        AutoDirectingContext ctx = new AutoDirectingContext(3L, 1L, chapter, List.of(), config, null);

        when(autoDirecting.prepareContext(eq(3L), eq(1L), any(AutoDirectChapterRequest.class))).thenReturn(ctx);
        when(autoDirecting.invokeDirectorModel(eq(ctx), any())).thenReturn("{\"scenes\":[]}");
        when(lifecycle.appendDelta(any(), anyString())).thenReturn(true);
        when(lifecycle.canContinue(any())).thenReturn(false);

        CreativeExecutionProperties props = new CreativeExecutionProperties(
                Duration.ofSeconds(30), Duration.ofSeconds(10), Duration.ofSeconds(1),
                Duration.ofSeconds(10), Duration.ofMillis(100), 10);
        AutoDirectChapterStepExecutor executor = new AutoDirectChapterStepExecutor(
                autoDirecting, lifecycle, props, scheduler, objectMapper);

        CreativeStepInput stepInput = new CreativeStepInput(
                "{\"chapterId\":10}",
                CreativeOperationType.AUTO_DIRECT_CHAPTER,
                new CreativeResourceReference(CreativeResourceType.CHAPTER, 10L));
        ClaimedCreativeStep claim = new ClaimedCreativeStep(
                "step-2", "run-2", CreativeStepType.AUTO_DIRECT_CHAPTER,
                "inst-1", 1L, objectMapper.writeValueAsString(stepInput),
                1L, 3L, null, LocalDateTime.now().plusMinutes(30),
                AgentPermissionPolicy.PROPOSE_CHANGES, null, null, null);

        executor.execute(claim);

        verify(lifecycle).acknowledgeCancellation(claim);
        verify(autoDirecting, never()).persistStructuredDirectingJson(anyLong(), anyLong(), anyLong(), anyString(), anyString(), any());
    }
}
