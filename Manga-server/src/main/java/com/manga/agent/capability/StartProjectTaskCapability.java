package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.DirectorProjectTask;
import com.manga.agent.application.DirectorProjectTaskService;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import com.manga.agent.domain.AgentPermissionPolicy;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.stream.Collectors;

/** 让项目管理助手依据资源和业务目标调用已有专用任务。 */
@Component
public class StartProjectTaskCapability implements MangaAgentCapability {
    private static final String OPERATIONS = Arrays.stream(DirectorProjectTask.Operation.values())
            .map(operation -> "\"" + operation.name() + "\"").collect(Collectors.joining(","));
    private static final String SCHEMA = """
            {"type":"object","additionalProperties":false,"required":["operationType","resourceId"],"properties":{
              "operationType":{"type":"string","enum":[%s]},"resourceId":{"type":"integer","minimum":1},
              "instruction":{"type":"string","maxLength":12000},
              "video":{"type":"object","additionalProperties":false,"required":["prompt","seconds","aspectRatio"],
                "properties":{"configId":{"type":"integer","minimum":1},"prompt":{"type":"string"},
                  "seconds":{"type":"integer","minimum":4,"maximum":12},"aspectRatio":{"type":"string"}}}}}
            """.formatted(OPERATIONS);
    private final DirectorProjectTaskService tasks;
    private final ChangeSetProposalService proposals;
    private final ChangeSetCodec codec;
    private final ObjectMapper mapper;
    private final CapabilityDescriptor descriptor;

    public StartProjectTaskCapability(DirectorProjectTaskService tasks, ChangeSetProposalService proposals,
            ChangeSetCodec codec, ObjectMapper mapper) {
        this.tasks = tasks;
        this.proposals = proposals;
        this.codec = codec;
        this.mapper = mapper;
        String description = "在当前项目调度专用任务。PARSE_SCRIPT 用剧本ID，EXTRACT_CHAPTER_ASSETS 和 GENERATE_CHAPTER_STORYBOARD"
                + " 用章节ID，GENERATE_SCRIPT_CHAPTER 用项目ID，GENERATE_SHOT_IMAGE 和 GENERATE_SHOT_VIDEO 用镜头ID，"
                + " GENERATE_ASSET_IMAGE 用已保存生成设置的资产图片项ID。视频需要 video。资产识别先提交审批，批准后由章节资产识别师"
                + "登记资产。其他任务返回独立 runId，适用原有任务审批。使用 get_project_task 核对实际结果。";
        var schema = CapabilityContractSupport.readOnlyDescriptor(mapper, CapabilityName.START_PROJECT_TASK, description, SCHEMA, 1);
        descriptor = new CapabilityDescriptor(schema.name(), description, schema.inputSchema(), schema.schemaSha256(),
                false, false, AgentPermissionPolicy.PROPOSE_CHANGES, 1);
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return descriptor;
    }

    /** 专用写入任务先记录审批草稿，其余走已有任务受理和执行路径。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        var task = codec.validateForTool(command.input(), DirectorProjectTask.class);
        String title = task.operationType().getLabel();
        if (task.operationType().requiresLaunchApproval()) {
            var proposal = proposals.propose(ChangeSetKind.PROJECT_TASK, command.input(), context);
            return new CapabilityResult(mapper.valueToTree(proposal), new CapabilitySummary(title, "已提交任务审批"));
        }
        var run = tasks.start(task, context);
        return new CapabilityResult(mapper.valueToTree(run), new CapabilitySummary(title, "任务已受理",
                title, new CapabilityTarget(CapabilityTarget.Kind.PROJECT_TASK, run.runId(), null)));
    }
}
