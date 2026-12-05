package com.manga.controller;

import com.manga.common.api.ApiResponse;
import com.manga.dto.AuthResponse;
import com.manga.dto.LoginRequest;
import com.manga.dto.LogoutRequest;
import com.manga.dto.RefreshTokenRequest;
import com.manga.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 提供账号密码登录、游客登录、刷新令牌续期与退出登录吊销接口。
 */
@RestController
@RequestMapping("/api/v1/auth")
@Slf4j
@RequiredArgsConstructor
public class AuthController {

    /** 认证与令牌续期业务服务。 */
    private final AuthService authService;

    /**
     * 校验账号密码并返回访问令牌与刷新令牌。
     */
    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request) {
        log.info("[AuthController#login] request username={}", request.username());
        AuthResponse result = authService.login(request);
        log.info(
                "[AuthController#login] response userId={} guest={} roles={} expiresInSeconds={} refreshExpiresInSeconds={}",
                result.user().id(),
                result.user().guest(),
                result.user().roles(),
                result.expiresIn(),
                result.refreshExpiresIn()
        );
        return ApiResponse.success(result);
    }

    /**
     * 使用有效刷新令牌无感轮换签发新的访问令牌和刷新令牌。
     */
    @PostMapping("/refresh")
    public ApiResponse<AuthResponse> refresh(@Valid @RequestBody RefreshTokenRequest request) {
        log.info("[AuthController#refresh] request");
        AuthResponse result = authService.refresh(request);
        log.info(
                "[AuthController#refresh] response userId={} roles={} expiresInSeconds={} refreshExpiresInSeconds={}",
                result.user().id(),
                result.user().roles(),
                result.expiresIn(),
                result.refreshExpiresIn()
        );
        return ApiResponse.success(result);
    }

    /**
     * 幂等退出登录并吊销对应刷新令牌。
     */
    @PostMapping("/logout")
    public ApiResponse<Void> logout(@Valid @RequestBody(required = false) LogoutRequest request) {
        log.info("[AuthController#logout] request");
        authService.logout(request);
        return ApiResponse.success(null);
    }

    /**
     * 无需账号即可创建短期游客身份。
     */
    @PostMapping("/guest")
    public ApiResponse<AuthResponse> loginAsGuest() {
        log.info("[AuthController#loginAsGuest] request");
        AuthResponse result = authService.loginAsGuest();
        log.info(
                "[AuthController#loginAsGuest] response guest={} roles={} expiresInSeconds={}",
                result.user().guest(),
                result.user().roles(),
                result.expiresIn()
        );
        return ApiResponse.success(result);
    }
}
