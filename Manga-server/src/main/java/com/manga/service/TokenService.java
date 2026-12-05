package com.manga.service;

import com.manga.common.constant.SecurityConstants;
import com.manga.common.enums.RegistrationSource;
import com.manga.common.enums.UserRole;
import com.manga.config.properties.MangaSecurityProperties;
import com.manga.dto.AuthResponse;
import com.manga.dto.CurrentUserResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;

/**
 * 负责为正式用户和游客签发访问令牌（JWT），并在需要时一并封装刷新令牌回执。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class TokenService {

    /** JWT 编码器。 */
    private final JwtEncoder jwtEncoder;
    /** 安全与令牌有效期配置。 */
    private final MangaSecurityProperties securityProperties;
    /** 签发时间戳使用的 UTC 时钟。 */
    private final Clock clock = Clock.systemUTC();

    /**
     * 根据主体信息和令牌类型签发仅含访问令牌的 Bearer Token 响应。
     */
    public AuthResponse issue(
            Long userId,
            String username,
            String displayName,
            Set<UserRole> roles,
            RegistrationSource registrationSource,
            boolean guest) {
        return issue(userId, username, displayName, roles, registrationSource, guest, null);
    }

    /**
     * 根据主体信息和令牌类型签发访问令牌，并附加可选的刷新令牌信息。
     *
     * @param userId 用户主键，游客为空
     * @param username 登录用户名
     * @param displayName 显示名称
     * @param roles 角色集合
     * @param registrationSource 注册来源
     * @param guest 是否为游客
     * @param refreshToken 可选的新签发刷新令牌
     * @return 完整认证响应
     */
    public AuthResponse issue(
            Long userId,
            String username,
            String displayName,
            Set<UserRole> roles,
            RegistrationSource registrationSource,
            boolean guest,
            IssuedRefreshToken refreshToken) {
        Duration timeToLive = guest
                ? securityProperties.jwt().guestTokenTtl()
                : securityProperties.jwt().accessTokenTtl();
        Instant issuedAt = clock.instant();
        Instant expiresAt = issuedAt.plus(timeToLive);
        var roleCodes = roles.stream().map(UserRole::name).sorted().toList();

        JwtClaimsSet.Builder claimsBuilder = JwtClaimsSet.builder()
                .issuer(securityProperties.jwt().issuer())
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .subject(username)
                .claim(SecurityConstants.DISPLAY_NAME_CLAIM, displayName)
                .claim(SecurityConstants.GUEST_CLAIM, guest)
                .claim(SecurityConstants.ROLES_CLAIM, roleCodes);
        if (userId != null) {
            claimsBuilder.claim(SecurityConstants.USER_ID_CLAIM, userId);
        }

        JwsHeader headers = JwsHeader.with(MacAlgorithm.HS256).build();
        String accessToken = jwtEncoder.encode(JwtEncoderParameters.from(headers, claimsBuilder.build()))
                .getTokenValue();
        CurrentUserResponse user = new CurrentUserResponse(
                userId,
                username,
                displayName,
                guest,
                roleCodes,
                null,
                registrationSource == null ? null : registrationSource.name(),
                null,
                null
        );
        log.debug("JWT issued userId={} guest={} roles={} ttlSeconds={} hasRefreshToken={}",
                userId, guest, roleCodes, timeToLive.toSeconds(), refreshToken != null);
        return new AuthResponse(
                SecurityConstants.TOKEN_TYPE,
                accessToken,
                timeToLive.toSeconds(),
                refreshToken == null ? null : refreshToken.rawToken(),
                refreshToken == null ? null : refreshToken.expiresInSeconds(),
                user
        );
    }
}
