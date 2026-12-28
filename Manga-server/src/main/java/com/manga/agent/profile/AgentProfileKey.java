package com.manga.agent.profile;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.manga.agent.domain.CreativeRuntimeMessages;

import java.util.Arrays;

/**
 * 定义项目实际使用的内置 Agent 身份。
 */
public enum AgentProfileKey {

    /** 理解用户目标、读取项目资料并提交创作提案。 */
    MANGA_DIRECTOR("manga_director"),

    /** 结合之前的剧情与当章原文，更新项目故事概述。 */
    STORY_ANALYST("story_analyst"),

    /** 将本章原文改编成有场次和有序表演段落的剧本。 */
    SCREENWRITER("screenwriter"),

    /** 按制作稿登记可复用的资产。 */
    CHAPTER_ASSET_EXTRACTOR("chapter_asset_extractor"),

    /** 依据出场证据为单个资产形态补充视觉设定。 */
    ASSET_VISUAL_DESIGNER("asset_visual_designer"),

    /** 按本章制作稿规划场次、剧情段和出场形态。 */
    STORYBOARD_PLANNER("storyboard_planner"),

    /** 统筹表演、摄影、对白和场内连续性。 */
    PERFORMANCE_DIRECTOR("performance_director");

    /** 持久化和指纹计算使用的稳定编码。 */
    private final String code;

    /** 绑定用于 JSON 快照、工具诊断和指纹计算的稳定编码。 */
    AgentProfileKey(String code) {
        this.code = code;
    }

    /** 返回稳定机器编码。 */
    @JsonValue
    public String code() {
        return code;
    }

    /** 制作链的结构化任务只接收本次输入，不注册业务工具。 */
    public boolean isStoryAgent() {
        return this != MANGA_DIRECTOR;
    }

    /** 按稳定机器编码恢复 Profile 标识。 */
    @JsonCreator
    public static AgentProfileKey fromCode(String code) {
        return Arrays.stream(values())
                .filter(key -> key.code.equals(code))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        CreativeRuntimeMessages.AGENT_PROFILE_UNKNOWN_TEMPLATE.formatted(code)));
    }
}
