package com.manga.agent.application;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.manga.agent.domain.AgentPermissionPolicy;
import com.manga.agent.domain.CreativeOperationType;
import com.manga.agent.domain.CreativeResourceType;
import com.manga.agent.generation.VideoGenerationMode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

import java.util.List;

import static com.manga.common.constant.ValidationConstants.SHOT_VIDEO_PROMPT_MAX_LENGTH;

/** 对话可调度的项目任务及其可信资源类型和执行权限。 */
public record DirectorProjectTask(
        /** 调用现有任务的业务类型。 */ @NotNull Operation operationType,
        /** 目标主键，项目和用户由助手运行提供。 */ @NotNull @Positive Long resourceId,
        /** 创作任务的说明，资产识别和资产图片使用平台任务说明。 */ @Size(max = 12000) String instruction,
        /** 页面视频任务所需的结构化选项。 */ @Valid VideoOptions video
) {
    /** 平台能力说明独立于已发布的角色提示词，新会话可直接使用。 */
    public static final String DIRECTOR_GUIDANCE = """

            项目业务调度规则：
            - 根据用户目标自主选择项目读取工具、已发布的专业 Agent，或 start_project_task 中列出的专用流程。
            - 用户要求识别、解析并保存章节资产时，先从剧本目录确定章节真实 ID，再调用 start_project_task，operationType 为 EXTRACT_CHAPTER_ASSETS。由平台审批并交给章节资产识别师登记，不用聊天文本代替保存。
            - 新增章节审批通过后平台会自动识别该章资产，不要重复启动同章任务。读取项目或章节资产、对应图片项用 list_project_assets；读取可用模型选项用 list_generation_options。
            - 生成视频优先用 propose_video_generation；镜头图片用 propose_image_generation；生成资产图片用 start_project_task 的 GENERATE_ASSET_IMAGE，目标使用已保存参数的资产图片项 ID。
            - start_project_task 可以发起剧本解析、章节与分镜创作等专用流程。根据工具契约使用真实目录和目标 ID，用户未指明且无法唯一定位时才询问。
            - 用户需要起草、润色资产图片提示词、镜头生图提示词、视频提示词或分镜字段时，以及在调用 propose_asset_edit（SAVE_VISUAL）、propose_image_generation 或 propose_video_generation 提交生图/生视频提案前，应优先调用 start_prompt_draft 由平台专用提示词设计师生成高精度纯英文提示词（新建设定图尚未有 visualId 时直接传 assetId 与 visualKind，用户有额外细节要求时填入 userInstruction），不要自行随手编写简略提示词；若工具直接返回 COMPLETED 与 value（以及配套中文译文 valueZh），请将英文写入 prompt/videoPrompt、并将 valueZh 一并写入 promptZh/negativePromptZh/videoPromptZh 落库保存；若仍在运行则再用 get_project_task 查询。
            - 用户手动指定资产和图片项的新增、修改或关联时用 propose_asset_edit。修改项目资料、章内已有故事板镜头或采用生成图时用 propose_project_edit，删除资源必须由用户明确指定目标。
            - 使用 list_project_tasks 找回项目任务并用 get_project_task 查询结果，查询媒体作业用 list_generation_jobs。区分提案已审批、任务已受理和业务已完成。
            - 用户明确要求停止某个项目任务时，用 cancel_project_task 请求停止。检查目标任务并报告平台状态，不能承诺供应商已停止处理。
            """;

    /** 避免视频参数被误用于其他业务。 */
    @AssertTrue
    @JsonIgnore
    public boolean isVideoScopeValid() {
        return (operationType == Operation.GENERATE_SHOT_VIDEO) == (video != null);
    }

    /** 映射专用运行的资源范围，工具调用方无法自行选择执行权限。 */
    @RequiredArgsConstructor
    @Getter
    public enum Operation {
        PARSE_SCRIPT(CreativeResourceType.SCRIPT, AgentPermissionPolicy.READ_ONLY, "解析项目剧本"),
        EXTRACT_CHAPTER_ASSETS(CreativeResourceType.CHAPTER, AgentPermissionPolicy.AUTOMATION, "识别并登记本章的角色、场景和道具"),
        GENERATE_CHAPTER_STORYBOARD(CreativeResourceType.CHAPTER, AgentPermissionPolicy.PROPOSE_CHANGES, "生成章节分镜"),
        GENERATE_SCRIPT_CHAPTER(CreativeResourceType.PROJECT, AgentPermissionPolicy.PROPOSE_CHANGES, "生成新章节"),
        GENERATE_SHOT_IMAGE(CreativeResourceType.STORYBOARD_SHOT, AgentPermissionPolicy.PROPOSE_CHANGES, "生成镜头图片"),
        GENERATE_SHOT_VIDEO(CreativeResourceType.STORYBOARD_SHOT, AgentPermissionPolicy.PROPOSE_CHANGES, "生成镜头视频"),
        GENERATE_ASSET_IMAGE(CreativeResourceType.ASSET_VISUAL, AgentPermissionPolicy.PROPOSE_CHANGES, "按图片项已保存的设置生成资产图片");

        private final CreativeResourceType targetType;
        private final AgentPermissionPolicy permission;
        private final String label;

        /** 业务执行复用现有手动运行契约。 */
        public CreativeOperationType runtimeType() {
            return CreativeOperationType.valueOf(name());
        }

        /** 资产识别专用运行会直接登记结果，因此由对话先确认启动。 */
        public boolean requiresLaunchApproval() {
            return this == EXTRACT_CHAPTER_ASSETS;
        }
    }

    /** 模型只能提供画面参数和已选择的配置，目标镜头由资源主键绑定。 */
    public record VideoOptions(
            @Positive Long configId,
            @NotBlank @Size(max = SHOT_VIDEO_PROMPT_MAX_LENGTH) String prompt,
            @Min(4) @Max(12) int seconds,
            @NotBlank @Size(max = 16) String aspectRatio,
            VideoGenerationMode mode,
            @Size(max = 2048) String firstFrameImage,
            @Size(max = 2048) String lastFrameImage,
            @Size(max = 8) List<@NotBlank @Size(max = 2048) String> referenceImages,
            @Size(max = 3) List<@NotBlank @Size(max = 2048) String> referenceAudios
    ) {
        public VideoOptions(Long configId, String prompt, int seconds, String aspectRatio) {
            this(configId, prompt, seconds, aspectRatio, null, null, null, null, null);
        }
    }

    /** 查询或停止任务时只提供持久化的运行标识。 */
    public record Reference(@NotBlank @Size(max = 36) String runId) {
    }
}
