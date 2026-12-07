package com.manga.integration.ai;

import com.manga.common.enums.AiProviderType;

import java.net.URI;

/** 定义 Agnes 默认地址及网关 URL 规范化规则。 */
public final class AgnesEndpoint {
    /** 默认根地址，用于表单预设及测试基准值。 */
    public static final String BASE_URL = AiProviderType.AGNES.defaultBaseUrl();
    /** OpenAI 兼容的默认版本化基础地址。 */
    public static final String VERSIONED_URL = BASE_URL + "/v1";

    private AgnesEndpoint() { }

    /** 校验配置地址是否为合法的 HTTP/HTTPS 网关地址（不含凭据、查询参数与锚点）。 */
    public static boolean supports(String address) {
        if (address == null || address.isBlank()) {
            return false;
        }
        String normalized = address.trim().replaceAll("/+$", "");
        try {
            URI uri = URI.create(normalized);
            boolean supportedScheme = "http".equalsIgnoreCase(uri.getScheme())
                    || "https".equalsIgnoreCase(uri.getScheme());
            return supportedScheme
                    && uri.getHost() != null
                    && !uri.getHost().isBlank()
                    && uri.getRawUserInfo() == null
                    && uri.getRawQuery() == null
                    && uri.getRawFragment() == null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    /** 提取网关根地址，剥离末尾斜杠及可选的 /v1 后缀，便于拼接 /v1/... 与 /agnesapi 路径。 */
    public static String rootBaseUrl(String address) {
        if (address == null || address.isBlank()) {
            return BASE_URL;
        }
        String normalized = address.trim().replaceAll("/+$", "");
        int schemeEnd = normalized.indexOf("://");
        int pathStart = schemeEnd >= 0 ? normalized.indexOf('/', schemeEnd + 3) : -1;
        if (pathStart >= 0 && normalized.endsWith("/v1")) {
            normalized = normalized.substring(0, normalized.length() - 3).replaceAll("/+$", "");
        }
        return normalized.isBlank() ? BASE_URL : normalized;
    }

    /** 生成版本化 OpenAI 兼容基础地址（确保以 /v1 结尾）。 */
    public static String versionedBaseUrl(String address) {
        return rootBaseUrl(address) + "/v1";
    }
}
