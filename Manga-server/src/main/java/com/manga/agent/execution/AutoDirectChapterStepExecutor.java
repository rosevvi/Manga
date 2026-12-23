package com.manga.agent.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.config.CreativeExecutionProperties;
import com.manga.agent.domain.CreativeActor;
import com.manga.agent.domain.CreativeErrorCode;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.domain.CreativeStepType;
import com.manga.agent.harness.AgentRuntimeException;
import com.manga.common.constant.AsyncConstants;
import com.manga.common.exception.BusinessException;
import com.manga.dto.directing.StoryboardDirectingContracts.SceneView;
import com.manga.dto.directing.StoryboardQcAndLineageContracts.AutoDirectChapterRequest;
import com.manga.service.StoryboardAutoDirectingService;
import com.manga.service.StoryboardAutoDirectingService.AutoDirectingContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * V2 AI 自动拆场异步步骤执行器：
 * 1) 短事务预加载章节与资产上下文；
 * 2) 在事务外持租约心跳调用导演文本模型（不占用数据库连接与行锁，支持任务管理器实时停止）；
 * 3) 模型返回后在 {@link CreativeStepLifecycleService#completeWithFence} 围栏内原子持久化场次、对白与三态分镜。
 */
@Component
@Slf4j
public class AutoDirectChapterStepExecutor implements CreativeStepExecutor {

    private final StoryboardAutoDirectingService autoDirectingService;
    private final CreativeStepLifecycleService lifecycleService;
    private final CreativeExecutionProperties executionProperties;
    private final TaskScheduler taskScheduler;
    private final ObjectMapper objectMapper;

    /** 注入 V2 自动拆场服务、步骤生命周期围栏与租约心跳调度器。 */
    public AutoDirectChapterStepExecutor(
            StoryboardAutoDirectingService autoDirectingService,
            CreativeStepLifecycleService lifecycleService,
            CreativeExecutionProperties executionProperties,
            @Qualifier(AsyncConstants.MANGA_LEASE_SCHEDULER) TaskScheduler taskScheduler,
            ObjectMapper objectMapper) {
        this.autoDirectingService = autoDirectingService;
        this.lifecycleService = lifecycleService;
        this.executionProperties = executionProperties;
        this.taskScheduler = taskScheduler;
        this.objectMapper = objectMapper;
    }

    /** 注册 V2 自动拆场步骤类型。 */
    @Override
    public CreativeStepType stepType() {
        return CreativeStepType.AUTO_DIRECT_CHAPTER;
    }

    /** 异步执行章节拆场：事务外推理，围栏内原子落库并输出人类可读进度摘要。 */
    @Override
    public void execute(ClaimedCreativeStep step) {
        if (Objects.isNull(step.projectId())) {
            throw new AgentRuntimeException(CreativeErrorCode.CAPABILITY_EXECUTION_FAILED, "缺少项目上下文，无法执行自动拆场");
        }
        AutoDirectChapterRequest request = parseRequest(step);
        AutoDirectingContext context;
        try {
            context = autoDirectingService.prepareContext(step.projectId(), step.userId(), request);
        } catch (BusinessException exception) {
            throw new AgentRuntimeException(CreativeErrorCode.CAPABILITY_EXECUTION_FAILED, exception.getMessage(), exception);
        }

        String chapterTitle = StringUtils.hasText(context.chapter().getTitle())
                ? context.chapter().getTitle().strip()
                : "章节 #" + context.chapter().getId();
        String modelName = StringUtils.hasText(context.config().defaultModel())
                ? context.config().defaultModel()
                : "默认文本模型";

        if (!lifecycleService.appendDelta(step,
                "开始为《" + chapterTitle + "》执行 V2 AI 自动拆场（模型：" + modelName
                        + "，已装载 " + context.assets().size() + " 项项目资产）…\n")) {
            lifecycleService.acknowledgeCancellation(step);
            return;
        }

        String rawJson;
        try (CreativeStepLeaseHeartbeat heartbeat = new CreativeStepLeaseHeartbeat(
                step, lifecycleService, executionProperties.stepLease(), taskScheduler)) {
            rawJson = autoDirectingService.invokeDirectorModel(context, heartbeat.lossSignal());
        } catch (BusinessException exception) {
            throw new AgentRuntimeException(CreativeErrorCode.CAPABILITY_EXECUTION_FAILED, exception.getMessage(), exception);
        } catch (AgentRuntimeException exception) {
            if (!lifecycleService.canContinue(step)) {
                lifecycleService.acknowledgeCancellation(step);
                return;
            }
            throw exception;
        }

        if (!lifecycleService.canContinue(step)) {
            lifecycleService.acknowledgeCancellation(step);
            return;
        }

        lifecycleService.appendDelta(step, "导演模型已返回结构化分场方案，正在校验并原子落库 V2 导演场次、跨镜对白与三态分镜…\n");

        String actor = CreativeActor.user(step.userId());
        String finalRawJson = rawJson;
        try {
            boolean completed = lifecycleService.completeWithFence(step, () -> {
                List<SceneView> scenes = autoDirectingService.persistStructuredDirectingJson(
                        step.projectId(),
                        context.chapter().getId(),
                        step.userId(),
                        actor,
                        finalRawJson,
                        context.assets());
                int totalShots = scenes.stream().mapToInt(s -> s.shots() == null ? 0 : s.shots().size()).sum();
                int totalDialogues = scenes.stream().mapToInt(s -> s.dialogues() == null ? 0 : s.dialogues().size()).sum();
                String summaryText = "已完成《" + chapterTitle + "》V2 AI 自动拆场：共生成 " + scenes.size()
                        + " 个导演场次（" + totalShots + " 个镜头、" + totalDialogues + " 条独立对白）。\n"
                        + scenes.stream()
                                .map(s -> "· " + s.sceneCode() + " " + s.title()
                                        + "（" + (s.shots() == null ? 0 : s.shots().size()) + " 镜）")
                                .collect(java.util.stream.Collectors.joining("\n"));
                lifecycleService.appendDelta(step, summaryText + "\n");
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("chapterId", context.chapter().getId());
                summary.put("chapterTitle", chapterTitle);
                summary.put("sceneCount", scenes.size());
                summary.put("shotCount", totalShots);
                summary.put("dialogueCount", totalDialogues);
                summary.put("sceneTitles", scenes.stream().map(SceneView::title).toList());
                summary.put("summary", summaryText);
                return writeJson(summary);
            });
            if (!completed) {
                log.info("Auto-direct step skipped commit because step was cancelled or lost lease stepId={}", step.stepId());
            }
        } catch (BusinessException exception) {
            throw new AgentRuntimeException(CreativeErrorCode.CAPABILITY_EXECUTION_FAILED, exception.getMessage(), exception);
        }
    }

    /** 从 Step 输入反序列化拆场请求，兼容任务管理器重试时的纯文本指令回退。 */
    private AutoDirectChapterRequest parseRequest(ClaimedCreativeStep step) {
        try {
            CreativeStepInput input = objectMapper.readValue(step.inputJson(), CreativeStepInput.class);
            Long fallbackChapterId = input != null && input.target() != null ? input.target().resourceId() : null;
            if (input != null && StringUtils.hasText(input.instruction())) {
                String trimmed = input.instruction().strip();
                if (trimmed.startsWith("{")) {
                    AutoDirectChapterRequest parsed = objectMapper.readValue(trimmed, AutoDirectChapterRequest.class);
                    if (parsed.chapterId() != null && parsed.chapterId() > 0) {
                        return parsed;
                    }
                    if (fallbackChapterId != null && fallbackChapterId > 0) {
                        return new AutoDirectChapterRequest(fallbackChapterId, parsed.configId(), parsed.extraDirection());
                    }
                }
            }
            if (fallbackChapterId != null && fallbackChapterId > 0) {
                return new AutoDirectChapterRequest(fallbackChapterId, null, null);
            }
            throw new AgentRuntimeException(CreativeErrorCode.CAPABILITY_EXECUTION_FAILED, "缺少有效的目标章节主键");
        } catch (AgentRuntimeException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new AgentRuntimeException(CreativeErrorCode.CAPABILITY_EXECUTION_FAILED,
                    "解析自动拆场任务参数失败：" + exception.getMessage(), exception);
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            return "{}";
        }
    }
}
