package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.CreativeManualRunQueryService;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.repository.ProjectRepository;
import jakarta.validation.constraints.Positive;
import org.springframework.stereotype.Component;

/** 允许助手从持久化项目任务历史找回运行与待审批作业。 */
@Component
public class ListProjectTasksCapability extends AbstractProjectReadCapability {
    private static final String SCHEMA = """
            {"type":"object","additionalProperties":false,"properties":{"beforeId":{"type":"integer","minimum":1}}}
            """;
    private final CreativeManualRunQueryService tasks;
    private final ChangeSetCodec codec;
    private final CapabilityDescriptor descriptor;

    /** 将项目范围与现有任务分页入口绑定。 */
    public ListProjectTasksCapability(ProjectRepository projects, ObjectMapper mapper,
            CreativeManualRunQueryService tasks, ChangeSetCodec codec) {
        super(projects, mapper);
        this.tasks = tasks;
        this.codec = codec;
        descriptor = CapabilityContractSupport.readOnlyDescriptor(mapper, CapabilityName.LIST_PROJECT_TASKS,
                "列出当前项目的专用创作任务、关联目标和状态。使用 nextBeforeId 查询更早任务，再用 get_project_task 读取实际结果。", SCHEMA, 1);
    }

    @Override
    public CapabilityDescriptor descriptor() {
        return descriptor;
    }

    /** 项目 ID 取自当前会话，模型只能选择分页位置。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        var query = codec.validateForTool(command.input(), Query.class);
        var project = requireAccessibleProject(context);
        var page = tasks.list(context.userId(), project.getId(), query.beforeId());
        return result(page, new CapabilitySummary("当前项目", page.items().size() + " 个任务"));
    }

    private record Query(@Positive Long beforeId) { }
}
