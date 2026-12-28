package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.DirectorProjectTask;
import com.manga.agent.application.DirectorProjectTaskService;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import com.manga.agent.domain.AgentPermissionPolicy;
import org.springframework.stereotype.Component;

/**
 * 项目管理助手调度项目专用创作任务的统一工具。
 */
@Component
public class StartProjectTaskCapability implements MangaAgentCapability {

    private static final String DESCRIPTION = "调度当前项目任务。EXTRACT_CHAPTER_ASSETS 传章节 ID，批准后登记资产并补全缺失的视觉设定。"
            + "GENERATE_ASSET_IMAGE 传已保存生成设置的资产图片项 ID。使用 get_project_task 核对实际结果。";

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
        this.descriptor = taskDescriptor(3L);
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
                title, new CapabilityTarget(CapabilityTarget.Kind.PROJECT_TASK, run.runId())));
    }

    private CapabilityDescriptor taskDescriptor(long version) {
        var schema = CapabilityContractSupport.readOnlyResourceDescriptor(
                mapper, CapabilityName.START_PROJECT_TASK, DESCRIPTION, version);
        return schema.withPolicy(false, false, AgentPermissionPolicy.PROPOSE_CHANGES);
    }
}
