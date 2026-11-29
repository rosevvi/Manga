package com.manga.agent.capability;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.manga.agent.domain.CreativeRuntimeMessages;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 定义可进入 Agent Blueprint 白名单的稳定能力标识。
 */
public enum CapabilityName {

    /** 读取项目基本信息和当前创作阶段。 */
    GET_PROJECT_OVERVIEW("get_project_overview"),
    /** 读取项目剧本元数据和章节目录。 */
    GET_SCRIPT_STRUCTURE("get_script_structure"),
    /** 读取项目内指定章节的正文与结构化结果。 */
    GET_CHAPTER_CONTENT("get_chapter_content"),
    /** 读取项目或章节下的分镜镜头列表。 */
    LIST_STORYBOARD_SHOTS("list_storyboard_shots"),
    /** 读取本次识别的正文及可复用目录。 */ READ_CHAPTER_ASSET_CONTEXT("read_chapter_asset_context"),
    /** 事务性登记整章识别结果。 */ REGISTER_CHAPTER_ASSETS("register_chapter_assets"),
    /** 保存章节变更草稿，业务写入必须等待审批。 */
    PROPOSE_SCRIPT_CHANGE("propose_script_change"),
    /** 保存批量分镜草稿提案，业务写入必须等待审批。 */
    PROPOSE_STORYBOARD_CHANGE("propose_storyboard_change"),
    /** 提交镜头图片提案，由平台按本轮审批方式推进生成。 */
    PROPOSE_IMAGE_GENERATION("propose_image_generation"),
    /** 提交本项目单镜头视频提案。 */ PROPOSE_VIDEO_GENERATION("propose_video_generation"),
    /** 读取本项目资产和图片项。 */ LIST_PROJECT_ASSETS("list_project_assets"),
    /** 读取当前用户可用于项目的生成配置。 */ LIST_GENERATION_OPTIONS("list_generation_options"),
    /** 读取本项目媒体生成进度。 */ LIST_GENERATION_JOBS("list_generation_jobs"),
    /** 按业务类型启动本项目的专用创作任务。 */ START_PROJECT_TASK("start_project_task"),
    /** 为项目内的已保存镜头或图片项生成单字段草稿。 */ START_PROMPT_DRAFT("start_prompt_draft"),
    /** 查询本项目已发起的创作任务与公开结果。 */ GET_PROJECT_TASK("get_project_task"),
    /** 列出本项目的专用创作任务。 */ LIST_PROJECT_TASKS("list_project_tasks"),
    /** 停止当前项目中的专用创作任务。 */ CANCEL_PROJECT_TASK("cancel_project_task"),
    /** 提出对项目资产或其章节引用的编辑。 */ PROPOSE_ASSET_EDIT("propose_asset_edit"),
    /** 提出对项目资料、剧本或已有分镜的编辑。 */ PROPOSE_PROJECT_EDIT("propose_project_edit"),
    /** 持久化委派计划并暂停 Director。 */ DELEGATE_CREATIVE_PLAN("delegate_creative_plan"),
    /** Worker 提交经过 schema 校验的不可变结果。 */ SUBMIT_CREATIVE_STEP_RESULT("submit_creative_step_result"),
    /** 读取授权范围内已完成的协作结果。 */ READ_DELEGATED_RESULT("read_delegated_result"),
    /** 发现管理员已发布的专业 Worker 配置。 */ LIST_AGENT_PROFILES("list_agent_profiles");

    /** AgentScope 工具和快照使用的稳定名称。 */
    private final String code;

    /** 绑定模型工具调用和 Blueprint 快照共同使用的能力名称。 */
    CapabilityName(String code) {
        this.code = code;
    }

    /** 返回稳定能力名称。 */
    @JsonValue
    public String code() {
        return code;
    }

    /** 按稳定机器编码恢复能力标识。 */
    @JsonCreator
    public static CapabilityName fromCode(String code) {
        return Arrays.stream(values())
                .filter(name -> name.code.equals(code))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        CreativeRuntimeMessages.CAPABILITY_UNKNOWN_TEMPLATE.formatted(code)));
    }

    /** 返回阶段二允许注册的完整只读能力集合。 */
    public static Set<CapabilityName> phaseTwoReadOnlyCapabilities() {
        return Set.of(GET_PROJECT_OVERVIEW, GET_SCRIPT_STRUCTURE, GET_CHAPTER_CONTENT, LIST_STORYBOARD_SHOTS);
    }

    /** Director 的完整工具上限，实际 Blueprint 再按请求权限缩小。 */
    public static Set<CapabilityName> directorCapabilities() {
        return Arrays.stream(values()).filter(name -> name != SUBMIT_CREATIVE_STEP_RESULT && !chapterAssetCapabilities().contains(name))
                .collect(Collectors.toUnmodifiableSet());
    }

    /** 仅专用章节任务可以读取导入上下文和登记本章资产。 */
    public static Set<CapabilityName> chapterAssetCapabilities() {
        return Set.of(READ_CHAPTER_ASSET_CONTEXT, REGISTER_CHAPTER_ASSETS);
    }

    /** 平台通用业务入口，升级已有项目管理助手时一起提供。 */
    public static Set<CapabilityName> directorProjectCapabilities() {
        return Set.of(PROPOSE_VIDEO_GENERATION, LIST_PROJECT_ASSETS, LIST_GENERATION_OPTIONS,
                LIST_GENERATION_JOBS, START_PROJECT_TASK, START_PROMPT_DRAFT, GET_PROJECT_TASK, LIST_PROJECT_TASKS, CANCEL_PROJECT_TASK,
                PROPOSE_ASSET_EDIT, PROPOSE_PROJECT_EDIT);
    }

    /** 返回剧本解析 Agent 所需的最小只读能力集合。 */
    public static Set<CapabilityName> scriptParserCapabilities() {
        return Set.of(GET_SCRIPT_STRUCTURE, GET_CHAPTER_CONTENT);
    }
}
