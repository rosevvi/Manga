package com.manga.common.enums;

/** 定义 AI 服务出站代理类型。 */
public enum AiProxyType {
    /** 不使用出站代理。 */
    NONE,
    /** 使用 HTTP 出站代理。 */
    HTTP,
    /** 使用 SOCKS5 出站代理。 */
    SOCKS5;

    /** 将空代理类型规范为不使用代理。 */
    public static AiProxyType normalize(AiProxyType proxyType) {
        return proxyType == null ? NONE : proxyType;
    }

    /** 判断当前代理类型是否启用代理。 */
    public boolean enabled() {
        return this != NONE;
    }
}
