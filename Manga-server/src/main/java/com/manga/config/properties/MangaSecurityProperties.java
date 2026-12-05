package com.manga.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.ConstructorBinding;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.util.List;

/**
 * 绑定 Manga 认证和跨域相关配置。
 */
@ConfigurationProperties(prefix = "manga.security")
public record MangaSecurityProperties(
        /** 允许跨域访问的前端来源。 */
        List<String> allowedOrigins,
        /** 跨域预检结果缓存时长。 */
        Duration corsMaxAge,
        /** JWT 签发与有效期配置。 */
        Jwt jwt,
        /** 首次初始化管理员配置。 */
        InitialAdmin initialAdmin
) {

    /**
     * 保存 JWT 签发、校验及有效期配置。
     */
    public record Jwt(
            /** JWT 签名密钥。 */
            String secret,
            /** JWT 签发方。 */
            String issuer,
            /** 正式用户访问令牌有效期。 */
            Duration accessTokenTtl,
            /** 游客访问令牌有效期。 */
            Duration guestTokenTtl,
            /** 刷新令牌滑动有效期，默认 7 天。 */
            @DefaultValue("7d") Duration refreshTokenTtl,
            /** 单次登录会话族最长绝对有效期，默认 30 天。 */
            @DefaultValue("30d") Duration maxSessionTtl
    ) {
        /** 默认刷新令牌滑动有效期。 */
        public static final Duration DEFAULT_REFRESH_TOKEN_TTL = Duration.ofDays(7);
        /** 默认单次登录会话族最长绝对有效期。 */
        public static final Duration DEFAULT_MAX_SESSION_TTL = Duration.ofDays(30);

        /** 显式标注全参规范构造作为 Spring Boot 配置绑定入口。 */
        @ConstructorBinding
        public Jwt {
            if (refreshTokenTtl == null) {
                refreshTokenTtl = DEFAULT_REFRESH_TOKEN_TTL;
            }
            if (maxSessionTtl == null) {
                maxSessionTtl = DEFAULT_MAX_SESSION_TTL;
            }
        }

        /** 兼容仅配置访问令牌和游客令牌有效期的旧构造调用。 */
        public Jwt(String secret, String issuer, Duration accessTokenTtl, Duration guestTokenTtl) {
            this(secret, issuer, accessTokenTtl, guestTokenTtl, DEFAULT_REFRESH_TOKEN_TTL, DEFAULT_MAX_SESSION_TTL);
        }
    }

    /**
     * 保存首次建库时创建管理员所需的信息。
     */
    public record InitialAdmin(
            /** 初始管理员用户名。 */
            String username,
            /** 初始管理员密码。 */
            String password,
            /** 初始管理员显示名称。 */
            String displayName
    ) {
    }
}
