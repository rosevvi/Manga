package com.manga.agent.blueprint;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.manga.common.enums.AiProviderType;
import com.manga.common.enums.ModelCallTimeout;
import com.manga.common.enums.ModelWebSearchMode;

/**
 * 固化不含密钥的模型路由信息和安全指纹。
 */
public record ModelSnapshot(
        /** 用户 AI 配置主键。 */ long configId,
        /** AI 服务协议或供应商类型。 */ AiProviderType providerType,
        /** 模型服务基础地址。 */ String baseUrl,
        /** 模型编码。 */ String modelName,
        /** 包含密钥密文摘要但不暴露密钥的配置指纹。 */ String securityFingerprint,
        /** Blueprint 编译时采用的上下文窗口大小。 */ int contextWindow,
        /** 新 Blueprint 冻结模型配置的时限，旧快照保留原指纹。 */
        @JsonInclude(JsonInclude.Include.NON_NULL) ModelCallTimeout callTimeout,
        /** 新 Blueprint 冻结模型配置的联网搜索模式，关闭或旧快照保持空值兼容原指纹。 */
        @JsonInclude(JsonInclude.Include.NON_NULL) ModelWebSearchMode webSearchMode
) {
    /** 兼容仅冻结基础路由参数的旧调用方构造。 */
    public ModelSnapshot(long configId, AiProviderType providerType, String baseUrl, String modelName,
            String securityFingerprint, int contextWindow) {
        this(configId, providerType, baseUrl, modelName, securityFingerprint, contextWindow, null, null);
    }

    /** 兼容冻结单次调用时限但未显式指定联网模式的旧调用方构造。 */
    public ModelSnapshot(long configId, AiProviderType providerType, String baseUrl, String modelName,
            String securityFingerprint, int contextWindow, ModelCallTimeout callTimeout) {
        this(configId, providerType, baseUrl, modelName, securityFingerprint, contextWindow, callTimeout, null);
    }
}
