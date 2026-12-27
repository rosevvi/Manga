package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.DirectorProjectTaskService;
import com.manga.agent.application.DirectorPromptDraftCommand;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.prompt.PromptDraftConstants;
import com.manga.agent.prompt.PromptDraftRequest.Field;
import com.manga.agent.prompt.PromptDraftService;
import com.manga.common.enums.AssetVisualKind;
import com.manga.dto.ProjectAssetContracts;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class StartPromptDraftCapability implements MangaAgentCapability {

    /** 工具摘要标题常量。 */
    private static final String SUMMARY_TITLE = "提示词草稿";

    /** 工具同步完成后的摘要文案。 */
    private static final String SUMMARY_COMPLETED = "已生成提示词草稿";

    /** 工具仍在后台执行时的摘要文案。 */
    private static final String SUMMARY_ACCEPTED = "草稿任务已受理";

    /** 工具摘要动作文案。 */
    private static final String SUMMARY_ACTION = "生成提示词草稿";

    private static final String DESCRIPTION =
            "调用提示词设计师，结合画风、章节和资产生成中文正向或负向提示词。传 assetId，以及已有项 visualId 或新建项 visualKind。"
                    + "可用 userInstruction 补充用户要求。优先返回 value，尚未完成时可使用 get_project_task 查询。此工具只生成文本。";

    /** 项目任务调度服务。 */
    private final DirectorProjectTaskService tasks;
    /** 协议校验编解码器。 */
    private final ChangeSetCodec codec;
    /** JSON 对象映射器。 */
    private final ObjectMapper mapper;
    /** 冻结的能力描述符。 */
    private final CapabilityDescriptor descriptor;

    /** 注册提示词草稿工具并计算稳定的 Schema 摘要。 */
    public StartPromptDraftCapability(DirectorProjectTaskService tasks, ChangeSetCodec codec, ObjectMapper mapper) {
        this.tasks = tasks;
        this.codec = codec;
        this.mapper = mapper;
        this.descriptor = draftDescriptor(DESCRIPTION, 4L);
    }

    /** 计算草稿工具的 Schema 指纹并保留提案权限门。 */
    private CapabilityDescriptor draftDescriptor(String description, long version) {
        var schema = CapabilityContractSupport.readOnlyResourceDescriptor(
                mapper, CapabilityName.START_PROMPT_DRAFT, description, version);
        return schema.withPolicy(false, false, AgentPermissionPolicy.PROPOSE_CHANGES);
    }

    /** 返回工具契约描述符。 */
    @Override
    public CapabilityDescriptor descriptor() {
        return descriptor;
    }

    /** 先在独立短事务中受理提示词草稿，再在事务外有界同步等待结果，避免长时间占用数据库事务连接。 */
    @Override
    public CapabilityResult execute(CapabilityCommand command, AgentRuntimeContext context) {
        Input input = codec.validateForTool(command.input(), Input.class);
        DirectorPromptDraftCommand draftCommand = DirectorPromptDraftCommand.builder()
                .field(input.field())
                .chapterId(input.chapterId())
                .assetId(input.assetId())
                .visualId(input.visualId())
                .visualKind(input.visualKind())
                .referenceVisualIds(input.referenceVisualIds())
                .width(input.width())
                .height(input.height())
                .userInstruction(input.userInstruction())
                .build();
        PromptDraftService.Result accepted = tasks.startPromptDraft(draftCommand, context);
        PromptDraftService.Result settled = tasks.awaitPromptDraft(accepted, context);
        String summaryStatus = settled.status() == CreativeRunStatus.COMPLETED ? SUMMARY_COMPLETED : SUMMARY_ACCEPTED;
        return toCapabilityResult(settled, summaryStatus);
    }

    /** 发布供助手和任务中心消费的统一结果。 */
    private CapabilityResult toCapabilityResult(PromptDraftService.Result result, String summaryStatus) {
        return new CapabilityResult(
                mapper.valueToTree(result),
                new CapabilitySummary(
                        SUMMARY_TITLE,
                        summaryStatus,
                        SUMMARY_ACTION,
                        new CapabilityTarget(CapabilityTarget.Kind.PROJECT_TASK, result.runId())));
    }

    /** 主助手调用提示词草稿工具的结构化入参。 */
    public record Input(
            /** 目标提示词字段。 */
            @NotNull Field field,
            /** 可选章节主键。 */
            @Positive Long chapterId,
            /** 资产图字段必填的项目资产主键。 */
            @NotNull @Positive Long assetId,
            /** 可选已保存资产图片项主键。 */
            @Positive Long visualId,
            /** 新建资产图片项时指定的图片视觉类型（如 FRONT / TURNAROUND / SCENE_DESIGN / PROP_DESIGN）。 */
            AssetVisualKind visualKind,
            /** 可选的同资产参考图主键列表。 */
            @Size(max = ProjectAssetContracts.MAX_REFERENCES) List<@NotNull @Positive Long> referenceVisualIds,
            /** 可选输出宽度像素。 */
            @Positive Integer width,
            /** 可选输出高度像素。 */
            @Positive Integer height,
            /** 可选的用户对话补充细节或微调说明。 */
            @Size(max = PromptDraftConstants.USER_INSTRUCTION_MAX_LENGTH) String userInstruction
    ) {
    }
}
