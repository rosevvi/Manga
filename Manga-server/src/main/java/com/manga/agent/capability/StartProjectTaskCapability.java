package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.DirectorProjectTask;
import com.manga.agent.application.DirectorProjectTaskService;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.changeset.ChangeSetKind;
import com.manga.agent.changeset.ChangeSetProposalService;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.harness.ToolInputValidationException;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 项目管理助手调度项目专用创作任务的统一工具。
 */
@Component
public class StartProjectTaskCapability implements MangaAgentCapability {

    private static final long INITIAL_VERSION = 1L;
    private static final long CURRENT_VERSION = 2L;
    private static final int V1_MAX_VIDEO_SECONDS = 12;
    private static final String DESCRIPTION = "在当前项目调度专用任务。PARSE_SCRIPT 用剧本ID，EXTRACT_CHAPTER_ASSETS 和 GENERATE_CHAPTER_STORYBOARD"
            + " 用章节ID，GENERATE_SCRIPT_CHAPTER 用项目ID，GENERATE_SHOT_IMAGE 和 GENERATE_SHOT_VIDEO 用镜头ID，"
            + " GENERATE_ASSET_IMAGE 用已保存生成设置的资产图片项ID。视频需要 video。资产识别先提交审批，批准后由章节资产识别师"
            + "登记资产。其他任务返回独立 runId，适用原有任务审批。使用 get_project_task 核对实际结果。";

    private final DirectorProjectTaskService tasks;
    private final ChangeSetProposalService proposals;
    private final ChangeSetCodec codec;
    private final ObjectMapper mapper;
    private final CapabilityDescriptor descriptor;
    private final List<MangaAgentCapability> legacyVersions;

    public StartProjectTaskCapability(DirectorProjectTaskService tasks, ChangeSetProposalService proposals,
            ChangeSetCodec codec, ObjectMapper mapper) {
        this.tasks = tasks;
        this.proposals = proposals;
        this.codec = codec;
        this.mapper = mapper;
        this.descriptor = taskDescriptor(CURRENT_VERSION);
        this.legacyVersions = List.of(new VersionedAgentCapability(taskDescriptor(INITIAL_VERSION), this::executeV1));
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return descriptor;
    }

    @Override
    public List<MangaAgentCapability> legacyVersions() {
        return legacyVersions;
    }

    /** 专用写入任务先记录审批草稿，其余走已有任务受理和执行路径。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        var task = codec.validateForTool(command.input(), DirectorProjectTask.class);
        return dispatch(task, command, context);
    }

    /** 恢复冻结在 v1 契约的在途任务，保持 12 秒上限校验。 */
    private CapabilityResult executeV1(CapabilityCommand command, AgentRuntimeContext context) {
        var task = codec.validateForTool(command.input(), DirectorProjectTask.class);
        if (task.video() != null && task.video().seconds() > V1_MAX_VIDEO_SECONDS) {
            throw new ToolInputValidationException(List.of(
                    new ToolInputValidationException.FieldIssue("video.seconds", "视频时长不能超过 12 秒")));
        }
        return dispatch(task, command, context);
    }

    private CapabilityResult dispatch(
            DirectorProjectTask task,
            CapabilityCommand command,
            AgentRuntimeContext context) {
        String title = task.operationType().getLabel();
        if (task.operationType().requiresLaunchApproval()) {
            var proposal = proposals.propose(ChangeSetKind.PROJECT_TASK, command.input(), context);
            return new CapabilityResult(mapper.valueToTree(proposal), new CapabilitySummary(title, "已提交任务审批"));
        }
        var run = tasks.start(task, context);
        return new CapabilityResult(mapper.valueToTree(run), new CapabilitySummary(title, "任务已受理",
                title, new CapabilityTarget(CapabilityTarget.Kind.PROJECT_TASK, run.runId(), null)));
    }

    private CapabilityDescriptor taskDescriptor(long version) {
        var schema = CapabilityContractSupport.readOnlyResourceDescriptor(
                mapper, CapabilityName.START_PROJECT_TASK, DESCRIPTION, version);
        return schema.withPolicy(false, false, AgentPermissionPolicy.PROPOSE_CHANGES);
    }
}
