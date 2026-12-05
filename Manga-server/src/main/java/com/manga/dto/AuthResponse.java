package com.manga.dto;

/**
 * 返回访问令牌、刷新令牌、各自有效期和当前身份信息。
 */
public record AuthResponse(
        /** 访问令牌类型。 */
        String tokenType,
        /** 访问令牌（JWT）。 */
        String accessToken,
        /** 访问令牌剩余有效期，单位为秒。 */
        long expiresIn,
        /** 用于无感续期访问令牌的刷新令牌；临时游客会话为空。 */
        String refreshToken,
        /** 刷新令牌剩余有效期（秒）；临时游客会话为空。 */
        Long refreshExpiresIn,
        /** 当前认证用户信息。 */
        CurrentUserResponse user
) {
    /** 兼容仅签发访问令牌（不含刷新令牌）的构造调用。 */
    public AuthResponse(String tokenType, String accessToken, long expiresIn, CurrentUserResponse user) {
        this(tokenType, accessToken, expiresIn, null, null, user);
    }
}
