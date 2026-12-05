package com.manga.dto;

import com.manga.common.enums.AiModelType;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.AiProxyType;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import static com.manga.common.constant.ValidationConstants.AI_API_KEY_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.AI_API_KEY_TOO_LONG;
import static com.manga.common.constant.ValidationConstants.AI_BASE_URL_INVALID;
import static com.manga.common.constant.ValidationConstants.AI_BASE_URL_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.AI_BASE_URL_REQUIRED;
import static com.manga.common.constant.ValidationConstants.AI_BASE_URL_TOO_LONG;
import static com.manga.common.constant.ValidationConstants.AI_MODEL_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.AI_MODEL_TOO_LONG;
import static com.manga.common.constant.ValidationConstants.AI_PROXY_HOST_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.AI_PROXY_HOST_TOO_LONG;
import static com.manga.common.constant.ValidationConstants.AI_PROXY_PASSWORD_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.AI_PROXY_PASSWORD_TOO_LONG;
import static com.manga.common.constant.ValidationConstants.AI_PROXY_PORT_INVALID;
import static com.manga.common.constant.ValidationConstants.AI_PROXY_USERNAME_MAX_LENGTH;
import static com.manga.common.constant.ValidationConstants.AI_PROXY_USERNAME_TOO_LONG;
import static com.manga.common.constant.ValidationConstants.AI_PROVIDER_REQUIRED;

/** 承载 AI 服务配置草稿的连接参数。 */
public record AiProviderConnectionTestRequest(
        /** 已保存 AI 服务配置主键。 */
        Long configId,
        /** AI 服务商类型。 */
        @NotNull(message = AI_PROVIDER_REQUIRED)
        AiProviderType providerType,
        /** 草稿所选模型用途，用于匹配 Agnes 图片或视频模型。 */
        AiModelType modelType,
        /** AI 服务基础地址。 */
        @NotBlank(message = AI_BASE_URL_REQUIRED)
        @Size(max = AI_BASE_URL_MAX_LENGTH, message = AI_BASE_URL_TOO_LONG)
        @Pattern(regexp = "^https?://.+", message = AI_BASE_URL_INVALID)
        String baseUrl,
        /** 默认模型编码，仅连接检测使用。 */
        @Size(max = AI_MODEL_MAX_LENGTH, message = AI_MODEL_TOO_LONG)
        String defaultModel,
        /** AI 服务 API Key 明文，仅在请求处理中短暂使用。 */
        @Size(max = AI_API_KEY_MAX_LENGTH, message = AI_API_KEY_TOO_LONG)
        String apiKey,
        /** 出站代理类型。 */
        AiProxyType proxyType,
        /** 出站代理主机。 */
        @Size(max = AI_PROXY_HOST_MAX_LENGTH, message = AI_PROXY_HOST_TOO_LONG)
        String proxyHost,
        /** 出站代理端口。 */
        @Min(value = 1, message = AI_PROXY_PORT_INVALID)
        @Max(value = 65535, message = AI_PROXY_PORT_INVALID)
        Integer proxyPort,
        /** 出站代理认证用户名。 */
        @Size(max = AI_PROXY_USERNAME_MAX_LENGTH, message = AI_PROXY_USERNAME_TOO_LONG)
        String proxyUsername,
        /** 出站代理密码明文，仅在请求处理中短暂使用。 */
        @Size(max = AI_PROXY_PASSWORD_MAX_LENGTH, message = AI_PROXY_PASSWORD_TOO_LONG)
        String proxyPassword,
        /** 是否移除已保存的代理密码。 */
        Boolean removeProxyPassword
) {
    /** 返回不包含密钥明文的日志字符串。 */
    @Override
    public String toString() {
        return "AiProviderConnectionTestRequest[configId=%s, providerType=%s, apiKeyPresent=%s]"
                .formatted(configId, providerType, apiKey != null && !apiKey.isBlank());
    }
}
