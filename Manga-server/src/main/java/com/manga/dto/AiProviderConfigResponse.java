package com.manga.dto;

import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProxyType;
import com.manga.common.enums.ModelCallTimeout;
import com.manga.common.enums.ModelWebSearchMode;

import java.time.LocalDateTime;
import java.util.List;

/** 返回 AI 服务配置摘要，凭据仅在服务端解密使用。 */
public record AiProviderConfigResponse(
        /** AI 服务配置主键。 */
        Long id,
        /** AI 服务配置名称。 */
        String name,
        /** AI 服务商类型。 */
        AiProviderType providerType,
        /** AI 服务基础地址。 */
        String baseUrl,
        /** 默认模型编码。 */
        String defaultModel,
        /** 此配置适用的模型用途。 */
        AiModelType modelType,
        /** 文本模型单次调用总时限。 */
        ModelCallTimeout callTimeout,
        /** 文本模型联网搜索模式。 */
        ModelWebSearchMode webSearchMode,
        /** 是否已经保存 API Key。 */
        boolean hasApiKey,
        /** API Key 脱敏摘要。 */
        String apiKeyHint,
        /** 服务商显示名称。 */
        String providerLabel,
        /** 服务商能力说明。 */
        String providerDescription,
        /** 服务商是否要求 API Key。 */
        boolean apiKeyRequired,
        /** 服务商支持的生成能力列表。 */
        List<String> capabilities,
        /** 出站代理类型。 */
        AiProxyType proxyType,
        /** 出站代理主机。 */
        String proxyHost,
        /** 出站代理端口。 */
        Integer proxyPort,
        /** 出站代理认证用户名。 */
        String proxyUsername,
        /** 是否已经保存代理密码。 */
        boolean hasProxyPassword,
        /** 代理密码脱敏摘要。 */
        String proxyPasswordHint,
        /** 配置是否启用。 */
        boolean enabled,
        /** 是否为默认配置。 */
        boolean defaultConfig,
        /** 配置备注。 */
        String remark,
        /** 创建时间。 */
        LocalDateTime createdAt,
        /** 最后更新时间。 */
        LocalDateTime updatedAt,
        /** 用户显式声明的自定义视频模型能力覆盖（为空表示使用内置目录）。 */
        VideoCapabilityOverride capabilityOverride
) {
    /** 兼容旧构造器。 */
    public AiProviderConfigResponse(
            Long id, String name, AiProviderType providerType, String baseUrl, String defaultModel,
            AiModelType modelType, ModelCallTimeout callTimeout, ModelWebSearchMode webSearchMode,
            boolean hasApiKey, String apiKeyHint, String providerLabel, String providerDescription,
            boolean apiKeyRequired, List<String> capabilities, AiProxyType proxyType, String proxyHost,
            Integer proxyPort, String proxyUsername, boolean hasProxyPassword, String proxyPasswordHint,
            boolean enabled, boolean defaultConfig, String remark, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this(id, name, providerType, baseUrl, defaultModel, modelType, callTimeout, webSearchMode,
                hasApiKey, apiKeyHint, providerLabel, providerDescription, apiKeyRequired, capabilities,
                proxyType, proxyHost, proxyPort, proxyUsername, hasProxyPassword, proxyPasswordHint,
                enabled, defaultConfig, remark, createdAt, updatedAt, null);
    }
}
