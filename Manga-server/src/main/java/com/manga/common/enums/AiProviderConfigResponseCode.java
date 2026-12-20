package com.manga.common.enums;

import com.manga.common.api.ResponseCode;

/** 定义 AI 服务配置模块的业务响应码。 */
public enum AiProviderConfigResponseCode implements ResponseCode {
    /** AI 服务配置不存在或无权访问。 */
    CONFIG_NOT_FOUND("AI_PROVIDER_CONFIG_NOT_FOUND", "AI 服务配置不存在或无权访问"),
    /** AI 服务配置名称冲突。 */
    CONFIG_NAME_CONFLICT("AI_PROVIDER_CONFIG_NAME_CONFLICT", "当前账号已存在同名 AI 服务配置"),
    /** 服务端缺少 AI 凭据加密密钥。 */
    ENCRYPTION_KEY_MISSING("AI_SECRET_ENCRYPTION_KEY_MISSING", "服务端尚未配置 AI 密钥加密密钥"),
    /** AI 凭据密文解密失败。 */
    SECRET_DECRYPTION_FAILED("AI_SECRET_DECRYPTION_FAILED", "API Key 无法解密，请重新保存该配置"),
    /** AI 服务基础地址无效。 */
    BASE_URL_INVALID("AI_BASE_URL_INVALID", "API Base URL 必须是有效的 HTTP 或 HTTPS 地址"),
    /** 服务商与模型用途不匹配。 */
    MODEL_TYPE_INVALID("AI_MODEL_TYPE_INVALID", "该服务商不支持所选模型用途"),
    /** 切换供应商时不可沿用另一供应商的密钥。 */
    MINIMAX_URL_INVALID("AI_MINIMAX_URL_INVALID", "请输入有效的 HTTP 或 HTTPS 网关地址，不含用户名、密码、查询参数或片段"),
    AGNES_KEY_REQUIRED("AI_AGNES_KEY_REQUIRED", "更换 Agnes 服务商配置时请填写当前供应商的 API Key"),
    /** AI 出站代理配置无效。 */
    PROXY_CONFIG_INVALID("AI_PROXY_CONFIG_INVALID", "代理配置不正确"),
    /** 当前供应商没有已接入的模型目录协议。 */
    MODEL_LIST_UNSUPPORTED("AI_MODEL_LIST_UNSUPPORTED", "该服务商暂不支持获取模型列表，请手动填写模型编码"),
    /** 上游模型目录要求提供密钥。 */
    MODEL_LIST_KEY_REQUIRED("AI_MODEL_LIST_KEY_REQUIRED", "请填写当前服务地址的 API Key"),
    /** 上游拒绝访问模型目录。 */
    MODEL_LIST_AUTH_FAILED("AI_MODEL_LIST_AUTH_FAILED", "服务商拒绝访问模型列表，请检查 API Key 和权限"),
    /** 上游限制模型目录查询频率。 */
    MODEL_LIST_RATE_LIMITED("AI_MODEL_LIST_RATE_LIMITED", "服务商限制了模型列表查询频率，请稍后重试"),
    /** 上游模型目录无法访问。 */
    MODEL_LIST_REQUEST_FAILED("AI_MODEL_LIST_REQUEST_FAILED", "获取模型列表失败，请检查服务地址、网络或代理配置"),
    /** 上游模型目录请求超时。 */
    MODEL_LIST_TIMEOUT("AI_MODEL_LIST_TIMEOUT", "获取模型列表超时，请稍后重试"),
    /** 上游响应不符合模型目录协议。 */
    MODEL_LIST_INVALID_RESPONSE("AI_MODEL_LIST_INVALID_RESPONSE", "服务商返回的模型列表格式无效或超出大小限制");

    /** 稳定业务编码。 */
    private final String code;
    /** 结果提示信息。 */
    private final String message;

    /** 初始化枚举项元数据。 */
    AiProviderConfigResponseCode(String code, String message) {
        this.code = code;
        this.message = message;
    }

    /** 返回响应编码。 */
    @Override
    public String code() {
        return code;
    }

    /** 返回响应描述。 */
    @Override
    public String message() {
        return message;
    }
}
