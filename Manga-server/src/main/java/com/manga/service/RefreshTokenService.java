package com.manga.service;

import com.manga.common.constant.AuditConstants;
import com.manga.common.constant.ExceptionMessageConstants;
import com.manga.common.constant.SecurityConstants;
import com.manga.common.enums.AuthResponseCode;
import com.manga.common.enums.UserStatus;
import com.manga.common.exception.BusinessException;
import com.manga.config.properties.MangaSecurityProperties;
import com.manga.dto.AuthResponse;
import com.manga.entity.AuthRefreshToken;
import com.manga.entity.UserAccount;
import com.manga.repository.AuthRefreshTokenRepository;
import com.manga.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

/**
 * 负责不透明刷新令牌的签发、单次原子轮换续期、登出吊销及修改密码后全端吊销。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class RefreshTokenService {

    /** 密码学安全随机源，用于生成 256 位高熵刷新令牌。 */
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    /** 刷新令牌仓储。 */
    private final AuthRefreshTokenRepository refreshTokenRepository;
    /** 用户账号仓储，用于在续期时复核最新账号状态与角色。 */
    private final UserRepository userRepository;
    /** 访问令牌签发服务。 */
    private final TokenService tokenService;
    /** 安全与令牌有效期配置。 */
    private final MangaSecurityProperties securityProperties;
    /** 统一时钟源，便于单元测试可控验证过期边界。 */
    private final Clock clock;

    /** 默认生产构造，使用系统默认时区时钟与数据库 DATETIME 语义保持一致。 */
    @org.springframework.beans.factory.annotation.Autowired
    public RefreshTokenService(
            AuthRefreshTokenRepository refreshTokenRepository,
            UserRepository userRepository,
            TokenService tokenService,
            MangaSecurityProperties securityProperties) {
        this(refreshTokenRepository, userRepository, tokenService, securityProperties, Clock.systemDefaultZone());
    }

    /**
     * 为刚完成身份认证的正式用户创建一条新的会话族与刷新令牌。
     *
     * @param userId 用户主键
     * @param actor 审计操作人
     * @return 新签发的刷新令牌明文及有效期
     */
    @Transactional
    public IssuedRefreshToken issueForLogin(long userId, String actor) {
        LocalDateTime now = LocalDateTime.now(clock);
        Duration refreshTtl = resolveRefreshTtl();
        Duration maxSessionTtl = resolveMaxSessionTtl(refreshTtl);
        LocalDateTime expiresAt = now.plus(refreshTtl);
        LocalDateTime absoluteExpiresAt = now.plus(maxSessionTtl);

        String rawToken = generateRawToken();
        String tokenHash = hashToken(rawToken);
        String familyId = UUID.randomUUID().toString();
        String effectiveActor = StringUtils.hasText(actor) ? actor : AuditConstants.SYSTEM_ACTOR;

        refreshTokenRepository.create(AuthRefreshToken.builder()
                .userId(userId)
                .familyId(familyId)
                .tokenHash(tokenHash)
                .expiresAt(expiresAt)
                .absoluteExpiresAt(absoluteExpiresAt)
                .createdBy(effectiveActor)
                .updatedBy(effectiveActor)
                .build());
        long expiresInSeconds = Math.max(1L, Duration.between(now, expiresAt).toSeconds());
        log.debug("Refresh token issued userId={} familyId={} ttlSeconds={}", userId, familyId, expiresInSeconds);
        return new IssuedRefreshToken(rawToken, expiresInSeconds);
    }

    /**
     * 使用客户端提交的刷新令牌原子轮换新的访问令牌与刷新令牌：
     * 复核账号仍存在且处于 ACTIVE 状态，采用最新角色与显示名签发新 JWT，并沿用会话族绝对过期上限。
     *
     * @param rawRefreshToken 客户端提交的刷新令牌明文
     * @return 全新的访问令牌、轮换后的刷新令牌及最新用户资料
     */
    @Transactional
    public AuthResponse refresh(String rawRefreshToken) {
        if (!StringUtils.hasText(rawRefreshToken)) {
            throw invalidRefreshToken();
        }
        String tokenHash = hashToken(rawRefreshToken.trim());
        AuthRefreshToken current = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(this::invalidRefreshToken);

        LocalDateTime now = LocalDateTime.now(clock);
        if (current.getRevokedAt() != null
                || !current.getExpiresAt().isAfter(now)
                || !current.getAbsoluteExpiresAt().isAfter(now)) {
            log.warn("Refresh token rejected due to expired or revoked state userId={} familyId={}",
                    current.getUserId(), current.getFamilyId());
            throw invalidRefreshToken();
        }

        UserAccount user = userRepository.findById(current.getUserId())
                .orElseThrow(() -> {
                    refreshTokenRepository.revokeByTokenHash(tokenHash, now, AuditConstants.SYSTEM_ACTOR);
                    return invalidRefreshToken();
                });
        if (user.getStatus() != UserStatus.ACTIVE) {
            refreshTokenRepository.revokeAllByUserId(user.getId(), now, AuditConstants.SYSTEM_ACTOR);
            log.warn("Refresh rejected because account is unavailable userId={}", user.getId());
            throw new BusinessException(AuthResponseCode.ACCOUNT_UNAVAILABLE, HttpStatus.FORBIDDEN);
        }

        String nextRawToken = generateRawToken();
        String nextTokenHash = hashToken(nextRawToken);
        if (!refreshTokenRepository.consumeActive(current.getId(), nextTokenHash, now, user.getUsername())) {
            log.warn("Refresh token atomic consume lost race userId={} familyId={}",
                    user.getId(), current.getFamilyId());
            throw invalidRefreshToken();
        }

        Duration refreshTtl = resolveRefreshTtl();
        LocalDateTime slidingExpiresAt = now.plus(refreshTtl);
        LocalDateTime nextExpiresAt = slidingExpiresAt.isAfter(current.getAbsoluteExpiresAt())
                ? current.getAbsoluteExpiresAt()
                : slidingExpiresAt;

        refreshTokenRepository.create(AuthRefreshToken.builder()
                .userId(user.getId())
                .familyId(current.getFamilyId())
                .tokenHash(nextTokenHash)
                .expiresAt(nextExpiresAt)
                .absoluteExpiresAt(current.getAbsoluteExpiresAt())
                .createdBy(user.getUsername())
                .updatedBy(user.getUsername())
                .build());

        long refreshExpiresInSeconds = Math.max(1L, Duration.between(now, nextExpiresAt).toSeconds());
        AuthResponse response = tokenService.issue(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getRoles(),
                user.getRegistrationSource(),
                false,
                new IssuedRefreshToken(nextRawToken, refreshExpiresInSeconds)
        );
        log.info("Access token refreshed userId={} familyId={} refreshTtlSeconds={}",
                user.getId(), current.getFamilyId(), refreshExpiresInSeconds);
        return response;
    }

    /**
     * 幂等吊销指定的刷新令牌（用于用户主动退出登录）。
     *
     * @param rawRefreshToken 待吊销刷新令牌明文，为空时直接忽略
     * @param actor 审计操作人
     */
    @Transactional
    public void revoke(String rawRefreshToken, String actor) {
        if (!StringUtils.hasText(rawRefreshToken)) {
            return;
        }
        String effectiveActor = StringUtils.hasText(actor) ? actor : AuditConstants.SYSTEM_ACTOR;
        int revoked = refreshTokenRepository.revokeByTokenHash(
                hashToken(rawRefreshToken.trim()), LocalDateTime.now(clock), effectiveActor);
        log.debug("Refresh token revoked count={}", revoked);
    }

    /**
     * 吊销指定用户的全部有效刷新令牌（用于修改密码或账号状态变更后强制旧会话失效）。
     *
     * @param userId 用户主键
     * @param actor 审计操作人
     */
    @Transactional
    public void revokeAllForUser(long userId, String actor) {
        String effectiveActor = StringUtils.hasText(actor) ? actor : AuditConstants.SYSTEM_ACTOR;
        int revoked = refreshTokenRepository.revokeAllByUserId(userId, LocalDateTime.now(clock), effectiveActor);
        log.info("Revoked all active refresh tokens userId={} count={}", userId, revoked);
    }

    /** 生成带固定前缀的 256 位随机不透明刷新令牌明文。 */
    private static String generateRawToken() {
        byte[] bytes = new byte[SecurityConstants.REFRESH_TOKEN_BYTE_LENGTH];
        SECURE_RANDOM.nextBytes(bytes);
        return SecurityConstants.REFRESH_TOKEN_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 计算刷新令牌明文的 SHA-256 小写十六进制摘要。 */
    static String hashToken(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance(SecurityConstants.TOKEN_HASH_ALGORITHM)
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(
                    ExceptionMessageConstants.ALGORITHM_UNAVAILABLE_TEMPLATE
                            .formatted(SecurityConstants.TOKEN_HASH_ALGORITHM),
                    exception);
        }
    }

    /** 解析已配置的刷新令牌滑动有效期，未配置或非正数时回退默认值。 */
    private Duration resolveRefreshTtl() {
        Duration configured = securityProperties != null && securityProperties.jwt() != null
                ? securityProperties.jwt().refreshTokenTtl()
                : null;
        return configured != null && !configured.isZero() && !configured.isNegative()
                ? configured
                : MangaSecurityProperties.Jwt.DEFAULT_REFRESH_TOKEN_TTL;
    }

    /** 解析会话族最长绝对有效期，且不小于单次刷新令牌滑动有效期。 */
    private Duration resolveMaxSessionTtl(Duration refreshTtl) {
        Duration configured = securityProperties != null && securityProperties.jwt() != null
                ? securityProperties.jwt().maxSessionTtl()
                : null;
        Duration resolved = configured != null && !configured.isZero() && !configured.isNegative()
                ? configured
                : MangaSecurityProperties.Jwt.DEFAULT_MAX_SESSION_TTL;
        return resolved.compareTo(refreshTtl) < 0 ? refreshTtl : resolved;
    }

    /** 构造统一的 401 刷新令牌无效异常。 */
    private BusinessException invalidRefreshToken() {
        return new BusinessException(AuthResponseCode.INVALID_REFRESH_TOKEN, HttpStatus.UNAUTHORIZED);
    }
}
