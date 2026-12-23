package com.manga.agent.application;

import com.manga.agent.api.CreativeRuntimeResponseCode;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeEventType;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceReference;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.domain.CreativeRunTriggerSource;
import com.manga.agent.domain.CreativeStepInput;
import com.manga.agent.domain.CreativeStepType;
import com.manga.agent.event.RunAcceptedEventPayload;
import com.manga.agent.generation.ImageGenerationChange;
import com.manga.agent.generation.ShotImageGenerationInput;
import com.manga.common.enums.CommonResponseCode;
import com.manga.common.exception.BusinessException;
import com.manga.entity.CreativeEvent;
import com.manga.entity.CreativeRun;
import com.manga.entity.CreativeStep;
import com.manga.repository.CreativeEventRepository;
import com.manga.repository.CreativeRunRepository;
import com.manga.repository.CreativeStepRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 基于失败或已停止的 Creative Run 原始参数发起一次新的重试运行，保留既有鉴权与幂等约束。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CreativeRunRetryService {

    private final CreativeRunRepository runRepository;
    private final CreativeStepRepository stepRepository;
    private final CreativeEventRepository eventRepository;
    private final CreativeRuntime creativeRuntime;
    private final ChangeSetCodec codec;

    /**
     * 复原原始 Run 的触发参数并创建新的运行实例，不直接修改历史失败记录。
     */
    public CreativeRunStartResult retry(String runId, long userId, String requestId) {
        CreativeRun original = runRepository.findOwned(runId, userId)
                .orElseThrow(() -> new BusinessException(CommonResponseCode.FORBIDDEN, HttpStatus.FORBIDDEN));
        if (original.getStatus() != CreativeRunStatus.FAILED
                && original.getStatus() != CreativeRunStatus.CANCELLED) {
            throw new BusinessException(CreativeRuntimeResponseCode.RUN_NOT_RETRYABLE, HttpStatus.CONFLICT);
        }
        if (original.getOperationType().isFieldDraft()) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
        }
        String effectiveRequestId = StringUtils.hasText(requestId)
                ? requestId.trim()
                : UUID.randomUUID().toString();
        CreativeStep rootStep = findRootStep(runId);
        CreativeStepInput stepInput = readStepInput(rootStep);
        String acceptedInstruction = readAcceptedInstruction(runId);

        StartCreativeRunCommand command = buildRetryCommand(
                original, userId, effectiveRequestId, rootStep, stepInput, acceptedInstruction);
        CreativeRunStartResult started = creativeRuntime.start(command);
        log.info("Creative Run retried userId={} sourceRunId={} newRunId={} operationType={}",
                userId, runId, started.runId(), original.getOperationType());
        return started;
    }

    private StartCreativeRunCommand buildRetryCommand(
            CreativeRun original,
            long userId,
            String requestId,
            CreativeStep rootStep,
            CreativeStepInput stepInput,
            String acceptedInstruction) {
        if (original.getTriggerSource() == CreativeRunTriggerSource.CONVERSATION) {
            String instruction = firstNonBlank(acceptedInstruction, stepInput == null ? null : stepInput.instruction());
            if (!StringUtils.hasText(instruction)) {
                throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
            }
            boolean autoApply = Boolean.TRUE.equals(original.getAutoApplyChanges())
                    && Objects.nonNull(original.getProjectId())
                    && Objects.nonNull(original.getPermissionPolicy())
                    && original.getPermissionPolicy().allows(AgentPermissionPolicy.PROPOSE_CHANGES);
            boolean autoApproveRisky = autoApply && Boolean.TRUE.equals(original.getAutoApproveRiskyChanges());
            return new StartCreativeRunCommand(
                    userId,
                    requestId,
                    CreativeRunTriggerSource.CONVERSATION,
                    CreativeOperationType.ASSISTANT_CHAT,
                    original.getConversationId(),
                    original.getProjectId(),
                    null,
                    original.getPermissionPolicy(),
                    instruction,
                    null,
                    autoApply,
                    autoApproveRisky);
        }

        CreativeResourceReference target = Objects.nonNull(original.getTargetType()) && Objects.nonNull(original.getTargetId())
                ? new CreativeResourceReference(original.getTargetType(), original.getTargetId())
                : (stepInput == null ? null : stepInput.target());
        if (Objects.isNull(original.getProjectId()) || Objects.isNull(target)) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
        }

        if (original.getOperationType() == CreativeOperationType.GENERATE_SHOT_IMAGE
                && Objects.nonNull(rootStep)
                && rootStep.getStepType() == CreativeStepType.SHOT_IMAGE_PROPOSAL) {
            ShotImageGenerationInput shotImage = readShotImageInput(stepInput);
            String instruction = firstNonBlank(acceptedInstruction, "生成镜头图片");
            return StartCreativeRunCommand.manual(
                    userId,
                    requestId,
                    null,
                    original.getProjectId(),
                    CreativeOperationType.GENERATE_SHOT_IMAGE,
                    target,
                    original.getPermissionPolicy(),
                    instruction,
                    shotImage);
        }

        if (original.getOperationType() == CreativeOperationType.GENERATE_SHOT_VIDEO
                || original.getOperationType() == CreativeOperationType.AUTO_DIRECT_CHAPTER) {
            String structuredPayload = firstNonBlank(stepInput == null ? null : stepInput.instruction(), acceptedInstruction);
            if (!StringUtils.hasText(structuredPayload)) {
                throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
            }
            return StartCreativeRunCommand.manual(
                    userId,
                    requestId,
                    null,
                    original.getProjectId(),
                    original.getOperationType(),
                    target,
                    original.getPermissionPolicy(),
                    structuredPayload,
                    null).withParentAndLabel(original.getParentRunId(), original.getTargetLabel());
        }

        String instruction = firstNonBlank(
                acceptedInstruction,
                stepInput == null ? null : stepInput.instruction(),
                defaultManualInstruction(original.getOperationType()));
        return StartCreativeRunCommand.manual(
                userId,
                requestId,
                null,
                original.getProjectId(),
                original.getOperationType(),
                target,
                original.getPermissionPolicy(),
                instruction,
                null);
    }

    private CreativeStep findRootStep(String runId) {
        return stepRepository.findByRunId(runId).stream()
                .filter(step -> Objects.isNull(step.getParentStepId()))
                .findFirst()
                .orElse(null);
    }

    private CreativeStepInput readStepInput(CreativeStep rootStep) {
        if (Objects.isNull(rootStep) || !StringUtils.hasText(rootStep.getInputJson())) {
            return null;
        }
        try {
            return codec.read(rootStep.getInputJson(), CreativeStepInput.class);
        } catch (RuntimeException exception) {
            log.warn("Failed to parse root step input for retry stepId={}", rootStep.getStepId(), exception);
            return null;
        }
    }

    private String readAcceptedInstruction(String runId) {
        List<CreativeEvent> batch = eventRepository.findBatchAfter(runId, 0L, 1);
        if (batch.isEmpty()) {
            return null;
        }
        CreativeEvent first = batch.getFirst();
        if (first.getEventType() != CreativeEventType.RUN_ACCEPTED || !StringUtils.hasText(first.getPayloadJson())) {
            return null;
        }
        try {
            RunAcceptedEventPayload payload = codec.read(first.getPayloadJson(), RunAcceptedEventPayload.class);
            return payload == null ? null : payload.instruction();
        } catch (RuntimeException exception) {
            log.warn("Failed to parse RUN_ACCEPTED payload for retry runId={}", runId, exception);
            return null;
        }
    }

    private ShotImageGenerationInput readShotImageInput(CreativeStepInput stepInput) {
        if (Objects.isNull(stepInput) || !StringUtils.hasText(stepInput.instruction())) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
        }
        try {
            ImageGenerationChange image = codec.read(stepInput.instruction(), ImageGenerationChange.class);
            if (Objects.isNull(image)) {
                throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
            }
            return new ShotImageGenerationInput(
                    image.provider(),
                    image.configId(),
                    image.model(),
                    image.prompt(),
                    image.width(),
                    image.height());
        } catch (BusinessException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new BusinessException(CreativeRuntimeResponseCode.TARGET_RESOURCE_INVALID, HttpStatus.BAD_REQUEST);
        }
    }

    private static String defaultManualInstruction(CreativeOperationType operationType) {
        return switch (operationType) {
            case EXTRACT_CHAPTER_ASSETS -> "重新识别当前章节资产并登记。";
            case GENERATE_ASSET_IMAGE -> "生成资产图片";
            case GENERATE_CHAPTER_STORYBOARD -> "重新为当前章节生成分镜并自动保存。";
            case AUTO_DIRECT_CHAPTER -> "重新为当前章节执行 AI 自动拆场 (V2)。";
            case PARSE_SCRIPT -> "解析项目剧本";
            case GENERATE_SCRIPT_CHAPTER -> "生成项目章节";
            case GENERATE_SHOT_IMAGE -> "生成镜头图片";
            default -> "重新执行当前创作任务";
        };
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (StringUtils.hasText(candidate)) {
                return candidate.trim();
            }
        }
        return null;
    }
}
