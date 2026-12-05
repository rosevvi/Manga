package com.manga.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.manga.common.constant.SecurityConstants;
import com.manga.common.enums.AuthResponseCode;
import com.manga.common.enums.RegistrationSource;
import com.manga.common.enums.UserRole;
import com.manga.common.enums.UserStatus;
import com.manga.common.exception.BusinessException;
import com.manga.config.properties.MangaSecurityProperties;
import com.manga.dto.AuthResponse;
import com.manga.dto.ChangePasswordRequest;
import com.manga.dto.LoginRequest;
import com.manga.dto.LogoutRequest;
import com.manga.entity.AuthRefreshToken;
import com.manga.entity.UserAccount;
import com.manga.mapper.AuthRefreshTokenMapper;
import com.manga.repository.AuthRefreshTokenRepository;
import com.manga.repository.RoleRepository;
import com.manga.repository.UserRepository;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtEncoder;

import java.nio.charset.StandardCharsets;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 验证刷新令牌 V26 迁移 SQL、单次原子轮换、会话族绝对上限、登出/改密吊销及安全配置绑定。
 */
class RefreshTokenServiceTests {

    private static final long USER_ID = 42L;
    private static final String USERNAME = "creator";

    @Test
    void v26MigrationSupportsIssueAtomicRotationReplayRejectionExpiryAndRevocation() throws Exception {
        var source = new UnpooledDataSource(
                "org.h2.Driver", "jdbc:h2:mem:refresh_token_verify;MODE=MySQL;DATABASE_TO_LOWER=TRUE", "sa", "");
        var configuration = new MybatisConfiguration(new Environment("refresh_token", new JdbcTransactionFactory(), source));
        configuration.setMapUnderscoreToCamelCase(true);
        configuration.addMapper(AuthRefreshTokenMapper.class);

        String v26Sql = new ClassPathResource("db/migration/V26__auth_refresh_token.sql")
                .getContentAsString(StandardCharsets.UTF_8);

        try (SqlSession session = new MybatisSqlSessionFactoryBuilder().build(configuration).openSession(true);
                Statement statement = session.getConnection().createStatement()) {
            for (String ddl : v26Sql.split(";")) {
                String trimmed = ddl.trim();
                if (!trimmed.isEmpty()) {
                    statement.execute(trimmed);
                }
            }

            AuthRefreshTokenRepository repository = new AuthRefreshTokenRepository(
                    session.getMapper(AuthRefreshTokenMapper.class));
            UserRepository userRepository = mock(UserRepository.class);
            UserAccount activeUser = UserAccount.builder()
                    .id(USER_ID)
                    .username(USERNAME)
                    .displayName("Original Creator")
                    .status(UserStatus.ACTIVE)
                    .registrationSource(RegistrationSource.PASSWORD)
                    .roles(EnumSet.of(UserRole.USER))
                    .build();
            when(userRepository.findById(USER_ID)).thenReturn(Optional.of(activeUser));

            JwtEncoder jwtEncoder = mock(JwtEncoder.class);
            when(jwtEncoder.encode(any())).thenAnswer(invocation -> {
                Jwt jwt = mock(Jwt.class);
                when(jwt.getTokenValue()).thenReturn("jwt-" + System.nanoTime());
                return jwt;
            });

            MangaSecurityProperties properties = new MangaSecurityProperties(
                    List.of(),
                    Duration.ofHours(1),
                    new MangaSecurityProperties.Jwt(
                            "test-secret-must-be-at-least-32-bytes-long",
                            "manga-server",
                            Duration.ofHours(2),
                            Duration.ofMinutes(30),
                            Duration.ofDays(7),
                            Duration.ofDays(10)
                    ),
                    null
            );
            TokenService tokenService = new TokenService(jwtEncoder, properties);
            AtomicReference<Instant> currentInstant = new AtomicReference<>(Instant.parse("2026-12-06T00:00:00Z"));
            Clock mutableClock = new Clock() {
                @Override
                public ZoneId getZone() {
                    return ZoneId.of("UTC");
                }

                @Override
                public Clock withZone(ZoneId zone) {
                    return this;
                }

                @Override
                public Instant instant() {
                    return currentInstant.get();
                }
            };
            RefreshTokenService service = new RefreshTokenService(
                    repository, userRepository, tokenService, properties, mutableClock);

            // 1. 登录签发：仅存 SHA-256 摘要，不存明文。
            IssuedRefreshToken first = service.issueForLogin(USER_ID, USERNAME);
            assertThat(first.rawToken()).startsWith(SecurityConstants.REFRESH_TOKEN_PREFIX);
            assertThat(first.expiresInSeconds()).isEqualTo(Duration.ofDays(7).toSeconds());
            AuthRefreshToken storedFirst = repository.findByTokenHash(RefreshTokenService.hashToken(first.rawToken()))
                    .orElseThrow();
            assertThat(storedFirst.getTokenHash()).doesNotContain(first.rawToken());
            assertThat(storedFirst.getRevokedAt()).isNull();

            // 2. 第 5 天续期：角色与显示名变更会被新 JWT 同步，滑动过期受 10 天绝对上限截断为剩余 5 天。
            currentInstant.set(Instant.parse("2026-12-11T00:00:00Z"));
            activeUser.setDisplayName("Updated Creator");
            activeUser.setRoles(EnumSet.of(UserRole.USER, UserRole.ADMIN));
            AuthResponse rotated = service.refresh(first.rawToken());
            assertThat(rotated.accessToken()).startsWith("jwt-");
            assertThat(rotated.refreshToken()).isNotBlank().isNotEqualTo(first.rawToken());
            assertThat(rotated.refreshExpiresIn()).isEqualTo(Duration.ofDays(5).toSeconds());
            assertThat(rotated.user().displayName()).isEqualTo("Updated Creator");
            assertThat(rotated.user().roles()).containsExactly("ADMIN", "USER");

            AuthRefreshToken consumedFirst = repository.findByTokenHash(RefreshTokenService.hashToken(first.rawToken()))
                    .orElseThrow();
            assertThat(consumedFirst.getRevokedAt()).isNotNull();
            assertThat(consumedFirst.getReplacedByHash()).isEqualTo(RefreshTokenService.hashToken(rotated.refreshToken()));

            // 3. 重放已轮换的旧令牌必须被拒绝（401 INVALID_REFRESH_TOKEN）。
            assertThatThrownBy(() -> service.refresh(first.rawToken()))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException business = (BusinessException) ex;
                        assertThat(business.getResponseCode()).isEqualTo(AuthResponseCode.INVALID_REFRESH_TOKEN);
                        assertThat(business.getStatus()).isEqualTo(HttpStatus.UNAUTHORIZED);
                    });

            // 4. 主动登出吊销后，新令牌立即失效。
            service.revoke(rotated.refreshToken(), USERNAME);
            assertThatThrownBy(() -> service.refresh(rotated.refreshToken()))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> assertThat(((BusinessException) ex).getResponseCode())
                            .isEqualTo(AuthResponseCode.INVALID_REFRESH_TOKEN));

            // 5. 禁用账号尝试续期返回 403 并自动吊销该用户全部活跃令牌。
            IssuedRefreshToken secondLogin = service.issueForLogin(USER_ID, USERNAME);
            activeUser.setStatus(UserStatus.DISABLED);
            assertThatThrownBy(() -> service.refresh(secondLogin.rawToken()))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> {
                        BusinessException business = (BusinessException) ex;
                        assertThat(business.getResponseCode()).isEqualTo(AuthResponseCode.ACCOUNT_UNAVAILABLE);
                        assertThat(business.getStatus()).isEqualTo(HttpStatus.FORBIDDEN);
                    });
            AuthRefreshToken revokedSecond = repository.findByTokenHash(RefreshTokenService.hashToken(secondLogin.rawToken()))
                    .orElseThrow();
            assertThat(revokedSecond.getRevokedAt()).isNotNull();

            // 6. 超过滑动有效期后拒绝续期。
            activeUser.setStatus(UserStatus.ACTIVE);
            IssuedRefreshToken thirdLogin = service.issueForLogin(USER_ID, USERNAME);
            currentInstant.set(currentInstant.get().plus(Duration.ofDays(8)));
            assertThatThrownBy(() -> service.refresh(thirdLogin.rawToken()))
                    .isInstanceOf(BusinessException.class)
                    .satisfies(ex -> assertThat(((BusinessException) ex).getResponseCode())
                            .isEqualTo(AuthResponseCode.INVALID_REFRESH_TOKEN));
        }
    }

    @Test
    void authServiceAndUserServiceWireRefreshIssueLogoutAndPasswordChangeRevocation() {
        UserRepository userRepository = mock(UserRepository.class);
        RoleRepository roleRepository = mock(RoleRepository.class);
        PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
        TokenService tokenService = mock(TokenService.class);
        RefreshTokenService refreshTokenService = mock(RefreshTokenService.class);

        UserAccount user = UserAccount.builder()
                .id(USER_ID)
                .username(USERNAME)
                .passwordHash(passwordEncoder.encode("OldPassword123"))
                .displayName("Creator")
                .status(UserStatus.ACTIVE)
                .registrationSource(RegistrationSource.PASSWORD)
                .roles(EnumSet.of(UserRole.USER))
                .build();
        when(userRepository.findByUsername(USERNAME)).thenReturn(Optional.of(user));
        when(userRepository.findById(USER_ID)).thenReturn(Optional.of(user));
        IssuedRefreshToken issued = new IssuedRefreshToken("mrt_token_1", 604800L);
        when(refreshTokenService.issueForLogin(USER_ID, USERNAME)).thenReturn(issued);
        when(tokenService.issue(any(), any(), any(), any(), any(), any(Boolean.class), any()))
                .thenReturn(new AuthResponse("Bearer", "jwt-1", 7200L, "mrt_token_1", 604800L, null));
        when(tokenService.issue(any(), any(), any(), any(), any(), any(Boolean.class)))
                .thenReturn(new AuthResponse("Bearer", "guest-jwt", 1800L, null));

        AuthService authService = new AuthService(userRepository, passwordEncoder, tokenService, refreshTokenService);
        AuthResponse loginResponse = authService.login(new LoginRequest(USERNAME, "OldPassword123"));
        assertThat(loginResponse.refreshToken()).isEqualTo("mrt_token_1");
        verify(refreshTokenService).issueForLogin(USER_ID, USERNAME);

        AuthResponse guestResponse = authService.loginAsGuest();
        assertThat(guestResponse.refreshToken()).isNull();

        authService.logout(new LogoutRequest("mrt_token_1"));
        verify(refreshTokenService).revoke("mrt_token_1", "SYSTEM");

        UserService userService = new UserService(userRepository, roleRepository, passwordEncoder, refreshTokenService);
        var principal = new com.manga.common.security.AuthenticatedUser(USER_ID, USERNAME, "Creator", false, List.of("USER"));
        SecurityContextHolder.getContext().setAuthentication(
                UsernamePasswordAuthenticationToken.authenticated(principal, null, List.of()));
        try {
            userService.changePassword(new ChangePasswordRequest("OldPassword123", "NewPassword456"));
            verify(refreshTokenService).revokeAllForUser(USER_ID, USERNAME);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void securityPropertiesBindDefaultAndCustomRefreshTokenDurations() {
        new ApplicationContextRunner()
                .withUserConfiguration(SecurityPropertiesBindingConfig.class)
                .withPropertyValues(
                        "manga.security.jwt.secret=test-secret-must-be-at-least-32-bytes-long",
                        "manga.security.jwt.issuer=manga-server",
                        "manga.security.jwt.access-token-ttl=2h",
                        "manga.security.jwt.guest-token-ttl=30m"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    MangaSecurityProperties props = context.getBean(MangaSecurityProperties.class);
                    assertThat(props.jwt().refreshTokenTtl()).isEqualTo(Duration.ofDays(7));
                    assertThat(props.jwt().maxSessionTtl()).isEqualTo(Duration.ofDays(30));
                });

        new ApplicationContextRunner()
                .withUserConfiguration(SecurityPropertiesBindingConfig.class)
                .withPropertyValues(
                        "manga.security.jwt.secret=test-secret-must-be-at-least-32-bytes-long",
                        "manga.security.jwt.issuer=manga-server",
                        "manga.security.jwt.access-token-ttl=1h",
                        "manga.security.jwt.guest-token-ttl=15m",
                        "manga.security.jwt.refresh-token-ttl=14d",
                        "manga.security.jwt.max-session-ttl=60d"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    MangaSecurityProperties props = context.getBean(MangaSecurityProperties.class);
                    assertThat(props.jwt().refreshTokenTtl()).isEqualTo(Duration.ofDays(14));
                    assertThat(props.jwt().maxSessionTtl()).isEqualTo(Duration.ofDays(60));
                });
    }

    /** 仅用于验证 MangaSecurityProperties 配置绑定的最小测试配置。 */
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(MangaSecurityProperties.class)
    static class SecurityPropertiesBindingConfig {
    }
}
