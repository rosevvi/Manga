package com.manga.dto;

import com.manga.common.constant.SecurityConstants;
import jakarta.validation.constraints.Size;

/**
 * 退出登录并吊销对应刷新令牌的请求载体。
 */
public record LogoutRequest(
        /** 可选的待吊销刷新令牌；为空时仅作幂等登出响应。 */
        @Size(max = SecurityConstants.REFRESH_TOKEN_MAX_LENGTH, message = "刷新令牌长度超出限制")
        String refreshToken
) {
}
