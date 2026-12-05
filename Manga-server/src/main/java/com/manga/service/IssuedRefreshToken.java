package com.manga.service;

/**
 * 后端签发或轮换后的刷新令牌明文及其剩余有效期（秒）。
 */
public record IssuedRefreshToken(
        /** 返回给客户端的刷新令牌明文（仅签发瞬间返回，服务端只持久化其 SHA-256 摘要）。 */
        String rawToken,
        /** 刷新令牌剩余有效期，单位为秒。 */
        long expiresInSeconds
) {
}
