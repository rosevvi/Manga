package com.manga.common.constant;

import java.util.Map;

/**
 * 统一维护文本模型联网搜索请求体参数键及默认负载常量，避免在业务代码中硬编码协议字段。
 */
public final class ModelWebSearchConstants {

    /** OpenAI Chat Completions 标准联网搜索配置参数键。 */
    public static final String PARAM_WEB_SEARCH_OPTIONS = "web_search_options";

    /** 阿里云百炼及兼容网关使用的联网搜索布尔开关参数键。 */
    public static final String PARAM_ENABLE_SEARCH = "enable_search";

    /** OpenAI {@code web_search_options} 参数对应的空对象默认负载。 */
    public static final Map<String, Object> EMPTY_WEB_SEARCH_OPTIONS = Map.of();

    /** 预构建的 OpenAI 标准联网搜索附加请求体参数。 */
    public static final Map<String, Object> OPENAI_WEB_SEARCH_BODY = Map.of(
            PARAM_WEB_SEARCH_OPTIONS, EMPTY_WEB_SEARCH_OPTIONS);

    /** 预构建的 {@code enable_search: true} 附加请求体参数。 */
    public static final Map<String, Object> ENABLE_SEARCH_FLAG_BODY = Map.of(
            PARAM_ENABLE_SEARCH, Boolean.TRUE);

    /** 禁止实例化常量类。 */
    private ModelWebSearchConstants() {
    }
}
