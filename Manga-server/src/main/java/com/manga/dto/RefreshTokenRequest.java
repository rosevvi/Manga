package com.manga.dto;

import com.manga.common.constant.SecurityConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 使用刷新令牌续期访问令牌的请求载体。
 */
public record RefreshTokenRequest(
        /** 登录或上次续期时下发的不透明刷新令牌。 */
        @NotBlank(message = "刷新令牌不能为空")
        @Size(max = SecurityConstants.REFRESH_TOKEN_MAX_LENGTH, message = "刷新令牌长度超出限制")
        String refreshToken
) {
}
