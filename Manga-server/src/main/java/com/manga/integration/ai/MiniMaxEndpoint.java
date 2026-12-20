package com.manga.integration.ai;

import com.manga.common.enums.AiModelType;

import java.net.URI;
import java.util.List;

/** MiniMax 的文本目录和 H3 媒体协议使用同一服务根地址。 */
public final class MiniMaxEndpoint {
    private static final int MAX_PORT = 65535;
    public static final String MAX_VIDEO_MODEL = "MiniMax-H3-Max";
    private static final List<String> VIDEO_MODELS = List.of(
            "MiniMax-H3", "MiniMax-H3-Highspeed", "MiniMax-H3-Lite", MAX_VIDEO_MODEL);

    private MiniMaxEndpoint() { }

    /** 官方服务和自建网关共用同一校验规则，凭据只从密钥字段读取。 */
    public static boolean supports(String address) {
        if (address == null || address.isBlank()) return false;
        try {
            URI uri = URI.create(address.trim());
            boolean http = "http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme());
            return http && uri.getHost() != null && !uri.getRawAuthority().endsWith(":")
                    && (uri.getPort() == -1 || (uri.getPort() > 0 && uri.getPort() <= MAX_PORT))
                    && uri.getRawUserInfo() == null && uri.getRawQuery() == null && uri.getRawFragment() == null;
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    /** 仅移除末尾的 API 版本段，保留反向代理前缀和自定义端口。 */
    public static String rootBaseUrl(String address) {
        String base = address.trim().replaceAll("/+$", "");
        String path = URI.create(base).getRawPath();
        return path.endsWith("/v1") || path.endsWith("/v2") ? base.substring(0, base.lastIndexOf('/')) : base;
    }

    /** 模型目录、对话及图片使用 v1，视频由适配器单独拼接 v2。 */
    public static String v1BaseUrl(String address) {
        return rootBaseUrl(address) + "/v1";
    }

    /** 文本目录不保证包含媒体，按已实现的协议列出媒体选项。 */
    public static List<String> mediaModels(AiModelType type) {
        if (type == AiModelType.IMAGE) return List.of("MiniMax-H3-Image");
        if (type == AiModelType.VIDEO) return VIDEO_MODELS;
        return List.of();
    }
}
