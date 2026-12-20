package com.manga.integration.ai;

import com.manga.common.enums.AiProviderType;

import java.net.URI;

/** 定义 APIMart 默认地址及网关 URL 规范化规则（兼容根地址与带 /v1 后缀地址）。 */
public final class ApiMartEndpoint {

    /** 合法 TCP 端口号上限。 */
    private static final int MAX_PORT = 65535;
    /** OpenAI 兼容版本化路径段。 */
    private static final String VERSION_V1_SUFFIX = "/v1";
    /** APIMart 默认根地址，用于表单预设及回退基准值。 */
    public static final String BASE_URL = AiProviderType.APIMART.defaultBaseUrl();
    /** APIMart 默认版本化接口基础地址。 */
    public static final String VERSIONED_URL = BASE_URL + VERSION_V1_SUFFIX;

    private ApiMartEndpoint() {
    }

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
                    && !uri.getRawAuthority().endsWith(":")
                    && (uri.getPort() == -1 || (uri.getPort() > 0 && uri.getPort() <= MAX_PORT))
                    && uri.getRawUserInfo() == null
                    && uri.getRawQuery() == null
                    && uri.getRawFragment() == null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    /** 提取网关根地址，剥离末尾斜杠及可选的 /v1 后缀，保留自定义反向代理路径前缀与端口。 */
    public static String rootBaseUrl(String address) {
        if (address == null || address.isBlank()) {
            return BASE_URL;
        }
        String normalized = address.trim().replaceAll("/+$", "");
        int schemeEnd = normalized.indexOf("://");
        int pathStart = schemeEnd >= 0 ? normalized.indexOf('/', schemeEnd + 3) : -1;
        if (pathStart >= 0 && normalized.endsWith(VERSION_V1_SUFFIX)) {
            normalized = normalized.substring(0, normalized.length() - VERSION_V1_SUFFIX.length())
                    .replaceAll("/+$", "");
        }
        return normalized.isBlank() ? BASE_URL : normalized;
    }

    /** 生成版本化接口基础地址（确保以 /v1 结尾）。 */
    public static String versionedBaseUrl(String address) {
        return rootBaseUrl(address) + VERSION_V1_SUFFIX;
    }
}
