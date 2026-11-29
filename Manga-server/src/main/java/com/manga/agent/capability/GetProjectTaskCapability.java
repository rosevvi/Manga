package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.DirectorProjectTask.Reference;
import com.manga.agent.application.DirectorProjectTaskService;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.CreativeOperationType;
import org.springframework.stereotype.Component;

/** 返回当前项目专用任务的持久化状态与实际结果。 */
@Component
public class GetProjectTaskCapability implements MangaAgentCapability {
    private final DirectorProjectTaskService tasks;
    private final ChangeSetCodec codec;
    private final ObjectMapper mapper;
    private final CapabilityDescriptor descriptor;

    public GetProjectTaskCapability(DirectorProjectTaskService tasks, ChangeSetCodec codec, ObjectMapper mapper) {
        this.tasks = tasks;
        this.codec = codec;
        this.mapper = mapper;
        descriptor = CapabilityContractSupport.readOnlyDescriptor(mapper, CapabilityName.GET_PROJECT_TASK,
                "查询当前项目内的专用任务。runId 使用任务受理结果中的标识。只有 COMPLETED 和结果回执可用于说明已经完成。", Reference.SCHEMA, 1);
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return descriptor;
    }

    /** 通过当前身份和绑定项目限制任务结果的读取范围。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        var query = codec.validateForTool(command.input(), Reference.class);
        var result = tasks.ownedTask(query.runId(), context);
        String summary = switch (result.status()) {
            case COMPLETED -> result.operationType() == CreativeOperationType.EXTRACT_CHAPTER_ASSETS && result.resultSummary() != null
                    ? result.resultSummary() : "任务已完成";
            case FAILED -> result.errorMessage() == null ? "任务失败" : result.errorMessage();
            case CANCELLED -> "任务已停止";
            default -> "任务尚未结束";
        };
        return new CapabilityResult(mapper.valueToTree(result), new CapabilitySummary(null, summary,
                "查询项目任务", new CapabilityTarget(CapabilityTarget.Kind.PROJECT_TASK, result.runId(), null)));
    }

}
