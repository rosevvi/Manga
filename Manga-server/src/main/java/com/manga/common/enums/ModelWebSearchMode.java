package com.manga.common.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 文本模型调用时的联网搜索模式，用于控制请求体中附加的上游搜索协议参数。
 */
@Getter
@RequiredArgsConstructor
public enum ModelWebSearchMode {

    /** 关闭联网搜索（默认行为，保持与历史配置兼容）。 */
    DISABLED("关闭联网搜索"),

    /** 开启联网搜索，按模型供应商类型自动选择对应的协议参数。 */
    AUTO("按服务商自动开启"),

    /** 强制使用 OpenAI Chat Completions 标准的 {@code web_search_options} 参数。 */
    OPENAI_WEB_SEARCH_OPTIONS("OpenAI web_search_options"),

    /** 强制使用兼容协议常见的布尔开关 {@code enable_search: true}（如阿里云百炼及同类网关）。 */
    ENABLE_SEARCH_FLAG("兼容 enable_search 开关");

    /** 历史配置或未显式指定时采用的默认联网模式。 */
    public static final ModelWebSearchMode DEFAULT = DISABLED;

    /** 用于展示或诊断的中文标签。 */
    private final String label;

    /**
     * 将可能为空的模式归一化为非空枚举值，兼容历史数据库记录与旧 Blueprint 快照。
     *
     * @param value 待解析的联网模式，可为 {@code null}
     * @return 非空的联网搜索模式
     */
    public static ModelWebSearchMode resolve(ModelWebSearchMode value) {
        return value == null ? DEFAULT : value;
    }

    /**
     * 判断当前模式是否启用了联网搜索能力。
     *
     * @return 启用联网搜索时返回 {@code true}
     */
    public boolean enabled() {
        return this != DISABLED;
    }
}
