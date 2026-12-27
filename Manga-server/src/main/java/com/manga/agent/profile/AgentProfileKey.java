package com.manga.agent.profile;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.manga.agent.domain.CreativeRuntimeMessages;

import java.util.Arrays;

/**
 * 定义项目实际使用的四个内置 Agent 身份。
 */
public enum AgentProfileKey {

    /** 理解用户目标、读取项目资料并提交创作提案。 */
    MANGA_DIRECTOR("manga_director"),

    /** 导入章节时登记可复用的资产。 */ CHAPTER_ASSET_EXTRACTOR("chapter_asset_extractor");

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
