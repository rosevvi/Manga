package com.manga.agent.capability;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.manga.agent.application.DirectorProjectTaskService;
import com.manga.agent.application.DirectorPromptDraftCommand;
import com.manga.agent.changeset.ChangeSetCodec;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeRunStatus;
import com.manga.agent.harness.ToolInputValidationException;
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

/**
 * 项目管理助手调用专用提示词设计师（{@code PROMPT_DESIGNER}）的统一工具门面：
 * 自动聚合项目世界观、画风预设、章节摘录、资产详情与基准图一致性锚点，同步等待并直接返回纯英文生图/生视频提示词或中文剧本草稿。
 */
@Component
public class StartPromptDraftCapability implements MangaAgentCapability {

    /** 工具契约的首版、次版及支持视觉演出方案（SHOT_STAGING）的当前版本。 */
    private static final long INITIAL_VERSION = 1;
    private static final long SECOND_VERSION = 2;
    private static final long CURRENT_VERSION = 3;
    private static final List<Field> LEGACY_FIELDS = List.of(Field.IMAGE_PROMPT, Field.IMAGE_NEGATIVE_PROMPT,
            Field.SHOT_CONTENT, Field.SHOT_DIALOGUE, Field.SHOT_SOUND_EFFECT, Field.VIDEO_PROMPT);
    private static final List<Field> V2_FIELDS = List.of(Field.IMAGE_PROMPT, Field.IMAGE_NEGATIVE_PROMPT,
            Field.SHOT_IMAGE_PROMPT, Field.SHOT_CONTENT, Field.SHOT_DIALOGUE, Field.SHOT_SOUND_EFFECT, Field.VIDEO_PROMPT);
    private static final String LEGACY_DESCRIPTION =
            "对当前项目中已保存的镜头或资产图片项生成单字段文本草稿。IMAGE_PROMPT 或 IMAGE_NEGATIVE_PROMPT 需要 assetId 和 visualId，"
                    + "镜头字段需要 shotId。chapterId 可选。使用 get_project_task 读取草稿。此工具只生成文本。";
    private static final String LEGACY_FIELD_UNSUPPORTED = "当前工具版本不支持该提示词字段";

    /** 工具摘要标题常量。 */
    private static final String SUMMARY_TITLE = "提示词草稿";

    /** 工具同步完成后的摘要文案。 */
    private static final String SUMMARY_COMPLETED = "已生成提示词草稿";

    /** 工具仍在后台执行时的摘要文案。 */
    private static final String SUMMARY_ACCEPTED = "草稿任务已受理";

    /** 工具摘要动作文案。 */
    private static final String SUMMARY_ACTION = "生成提示词草稿";

    /** 工具能力说明，指导主助手在资产设图、镜头演出深化、镜头生图与视频生成前优先复用专用设计师。 */
    private static final String DESCRIPTION =
            "调用平台专用提示词设计师或视觉演出导演（field=SHOT_STAGING 时自动路由至视觉演出导演，补全主体表演、空间设计、层次景致、分秒节拍与参考图建议），结合项目画风预设、世界观、章节原文与基准图锚点生成专业单字段草稿（IMAGE_PROMPT、IMAGE_NEGATIVE_PROMPT、SHOT_IMAGE_PROMPT、VIDEO_PROMPT 默认返回纯英文；角色/道具基础设定图自动强制纯白无影底与正交规范）。"
                    + "资产图片字段需传 assetId，以及 visualId（已有图片项）或 visualKind（新建设定图时必传，无需先保存）；镜头字段需传 shotId；"
                    + "可通过 userInstruction 传入用户对话里的补充要求。工具会优先同步等待并直接返回 value，若未终态再使用 get_project_task 读取。此工具只生成文本，不直接落库。";
    private static final String V2_DESCRIPTION =
            "调用平台专用提示词设计师，结合项目画风预设、世界观、章节原文与基准图锚点生成专业单字段提示词（IMAGE_PROMPT、IMAGE_NEGATIVE_PROMPT、SHOT_IMAGE_PROMPT、VIDEO_PROMPT 默认返回纯英文；角色/道具基础设定图自动强制纯白无影底与正交规范）。"
                    + "资产图片字段需传 assetId，以及 visualId（已有图片项）或 visualKind（新建设定图时必传，无需先保存）；镜头字段需传 shotId；"
                    + "可通过 userInstruction 传入用户对话里的补充要求。工具会优先同步等待并直接返回 value，若未终态再使用 get_project_task 读取。此工具只生成文本，不直接落库。";

    /** 项目任务调度服务。 */
    private final DirectorProjectTaskService tasks;
    /** 协议校验编解码器。 */
    private final ChangeSetCodec codec;
    /** JSON 对象映射器。 */
    private final ObjectMapper mapper;
    /** 冻结的能力描述符。 */
    private final CapabilityDescriptor descriptor;
    /** 恢复历史 Blueprint 时使用的首版工具。 */
    private final List<MangaAgentCapability> legacyVersions;

    /** 注册提示词草稿工具并计算稳定的 Schema 摘要。 */
    public StartPromptDraftCapability(DirectorProjectTaskService tasks, ChangeSetCodec codec, ObjectMapper mapper) {
        this.tasks = tasks;
        this.codec = codec;
        this.mapper = mapper;
        this.descriptor = draftDescriptor(DESCRIPTION, CURRENT_VERSION);
        this.legacyVersions = List.of(
                new VersionedAgentCapability(
                        draftDescriptor(LEGACY_DESCRIPTION, INITIAL_VERSION), this::executeInitialVersion),
                new VersionedAgentCapability(
                        draftDescriptor(V2_DESCRIPTION, SECOND_VERSION), this::executeSecondVersion));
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

    /** 恢复时允许调用仍可执行的首版草稿工具。 */
    @Override
    public List<MangaAgentCapability> legacyVersions() {
        return legacyVersions;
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
                .shotId(input.shotId())
                .userInstruction(input.userInstruction())
                .build();
        PromptDraftService.Result accepted = tasks.startPromptDraft(draftCommand, context);
        PromptDraftService.Result settled = tasks.awaitPromptDraft(accepted, context);
        String summaryStatus = settled.status() == CreativeRunStatus.COMPLETED ? SUMMARY_COMPLETED : SUMMARY_ACCEPTED;
        return toCapabilityResult(settled, summaryStatus);
    }

    /** 首版工具沿用旧入参和幂等标识，受理后立即返回以供原任务轮询。 */
    private CapabilityResult executeInitialVersion(CapabilityCommand command, AgentRuntimeContext context) {
        LegacyPromptDraftInput input = codec.validateForTool(command.input(), LegacyPromptDraftInput.class);
        if (!LEGACY_FIELDS.contains(input.field())) {
            throw new ToolInputValidationException(List.of(
                    new ToolInputValidationException.FieldIssue("field", LEGACY_FIELD_UNSUPPORTED)));
        }
        PromptDraftService.Result accepted = tasks.startPromptDraft(
                input.field(), input.chapterId(), input.assetId(), input.visualId(), input.shotId(), context);
        return toCapabilityResult(accepted, SUMMARY_ACCEPTED);
    }

    /** 次版工具兼容不含 SHOT_STAGING 的历史冻结规格。 */
    private CapabilityResult executeSecondVersion(CapabilityCommand command, AgentRuntimeContext context) {
        Input input = codec.validateForTool(command.input(), Input.class);
        if (!V2_FIELDS.contains(input.field())) {
            throw new ToolInputValidationException(List.of(
                    new ToolInputValidationException.FieldIssue("field", LEGACY_FIELD_UNSUPPORTED)));
        }
        return execute(command, context);
    }

    /** 发布供助手和任务中心消费的统一结果。 */
    private CapabilityResult toCapabilityResult(PromptDraftService.Result result, String summaryStatus) {
        return new CapabilityResult(
                mapper.valueToTree(result),
                new CapabilitySummary(
                        SUMMARY_TITLE,
                        summaryStatus,
                        SUMMARY_ACTION,
                        new CapabilityTarget(CapabilityTarget.Kind.PROJECT_TASK, result.runId(), null)));
    }

    /** 将枚举值格式化为 JSON Schema 枚举数组字面量。 */
    /** 主助手调用提示词草稿工具的结构化入参。 */
    public record Input(
            /** 目标提示词字段。 */
            @NotNull Field field,
            /** 可选章节主键。 */
            @Positive Long chapterId,
            /** 资产图字段必填的项目资产主键。 */
            @Positive Long assetId,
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
            /** 镜头字段必填的镜头主键。 */
            @Positive Long shotId,
            /** 可选的用户对话补充细节或微调说明。 */
            @Size(max = PromptDraftConstants.USER_INSTRUCTION_MAX_LENGTH) String userInstruction
    ) {
    }
}
