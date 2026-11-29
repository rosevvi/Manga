package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.DirectorProjectTask.Reference;
import com.manga.agent.application.DirectorProjectTaskService;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeRunStatus;
import org.springframework.stereotype.Component;

/** 在用户要求停止任务时复用已有取消流程。 */
@Component
public class CancelProjectTaskCapability implements MangaAgentCapability {
    private final DirectorProjectTaskService tasks;
    private final ChangeSetCodec codec;
    private final ObjectMapper mapper;
    private final CapabilityDescriptor descriptor;

    /** 本项目的真实任务标识由目录或任务受理回执提供。 */
    public CancelProjectTaskCapability(DirectorProjectTaskService tasks, ChangeSetCodec codec, ObjectMapper mapper) {
        this.tasks = tasks;
        this.codec = codec;
        this.mapper = mapper;
        String description = "用户明确要求停止时，取消当前项目中指定的专用任务。先核对任务，再提供真实 runId；只返回平台执行状态。";
        var schema = CapabilityContractSupport.readOnlyDescriptor(mapper, CapabilityName.CANCEL_PROJECT_TASK, description, Reference.SCHEMA, 1);
        descriptor = new CapabilityDescriptor(schema.name(), description, schema.inputSchema(), schema.schemaSha256(),
                false, false, AgentPermissionPolicy.PROPOSE_CHANGES, 1);
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return descriptor;
    }

    /** 返回取消后的持久化状态，不将停止请求当成供应商退出回执。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        var request = codec.validateForTool(command.input(), Reference.class);
        var result = tasks.cancel(request.runId(), context);
        String summary = switch (result.status()) {
            case CANCEL_REQUESTED -> "已请求停止";
            case CANCELLED -> "平台任务已停止";
            default -> "任务已经结束";
        };
        return new CapabilityResult(mapper.valueToTree(result), new CapabilitySummary(null, summary,
                "停止项目任务", new CapabilityTarget(CapabilityTarget.Kind.PROJECT_TASK, request.runId(), null)));
    }
}
