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
    /** 读取本次识别的正文及可复用目录。 */ READ_CHAPTER_ASSET_CONTEXT("read_chapter_asset_context"),
    /** 事务性登记整章识别结果。 */ REGISTER_CHAPTER_ASSETS("register_chapter_assets"),
    /** 保存章节变更草稿，业务写入必须等待审批。 */
    PROPOSE_SCRIPT_CHANGE("propose_script_change"),
    /** 读取本项目资产和图片项。 */ LIST_PROJECT_ASSETS("list_project_assets"),
    /** 读取当前用户可用于项目的生成配置。 */ LIST_GENERATION_OPTIONS("list_generation_options"),
    /** 读取本项目媒体生成进度。 */ LIST_GENERATION_JOBS("list_generation_jobs"),
    /** 按业务类型启动本项目的专用创作任务。 */ START_PROJECT_TASK("start_project_task"),
    /** 为项目内的资产图片项生成单字段草稿。 */ START_PROMPT_DRAFT("start_prompt_draft"),
    /** 查询本项目已发起的创作任务与公开结果。 */ GET_PROJECT_TASK("get_project_task"),
    /** 列出本项目的专用创作任务。 */ LIST_PROJECT_TASKS("list_project_tasks"),
    /** 停止当前项目中的专用创作任务。 */ CANCEL_PROJECT_TASK("cancel_project_task"),
    /** 提出对项目资产或其章节引用的编辑。 */ PROPOSE_ASSET_EDIT("propose_asset_edit"),
    /** 提出对项目资料或剧本的编辑。 */ PROPOSE_PROJECT_EDIT("propose_project_edit");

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

    /** 返回可缓存的项目只读能力集合。 */
    public static Set<CapabilityName> projectReadCapabilities() {
        return Set.of(GET_PROJECT_OVERVIEW, GET_SCRIPT_STRUCTURE, GET_CHAPTER_CONTENT);
    }

    /** Director 的完整工具上限，实际 Blueprint 再按请求权限缩小。 */
    public static Set<CapabilityName> directorCapabilities() {
        return Arrays.stream(values()).filter(name -> !chapterAssetCapabilities().contains(name))
                .collect(Collectors.toUnmodifiableSet());
    }

    /** 仅专用章节任务可以读取导入上下文和登记本章资产。 */
    public static Set<CapabilityName> chapterAssetCapabilities() {
        return Set.of(READ_CHAPTER_ASSET_CONTEXT, REGISTER_CHAPTER_ASSETS);
    }
}
