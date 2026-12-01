package com.laosuye.verflow.modules.system.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.config.AuthenticatedUser;
import com.laosuye.verflow.config.RedisLoginSessionService;
import com.laosuye.verflow.modules.system.dto.LoginRequest;
import com.laosuye.verflow.modules.system.dto.LoginResponse;
import com.laosuye.verflow.modules.system.dto.UserProfileResponse;
import com.laosuye.verflow.modules.system.service.LoginService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 多账号密码登录接口。按用户名校验用户表，登录态由 JWT 与 Redis 会话维护。
 *
 * @author laosuye
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuthController.class);

    /** 处理多账号密码登录的业务服务。 */
    @Autowired
    private LoginService loginService;

    /** 处理当前 JWT 对应的 Redis 登录会话。 */
    @Autowired
    private RedisLoginSessionService redisLoginSessionService;

    /**
     * 校验用户名与密码并签发访问令牌。
     *
     * @param request 包含用户名与密码的登录请求
     * @return 访问令牌；账号或密码错误时返回 401
     */
    @PostMapping("/login")
    @OperationLog(module = "安全认证", type = OperationType.LOGIN, desc = "用户登录",
            targetType = "SysUser", targetName = "#request.username")
    public ResponseEntity<ApiResponse<LoginResponse>> login(@Valid @RequestBody LoginRequest request) {
        LoginResponse loginResponse = loginService.login(request.username(), request.password());
        if (loginResponse == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(ApiResponse.failure(HttpStatus.UNAUTHORIZED.value(), "用户名或密码错误"));
        }
        return ResponseEntity.ok(ApiResponse.success(loginResponse));
    }

    /**
     * 查询当前 JWT 对应的基础用户信息。
     *
     * @param authentication Spring Security 已认证信息
     * @return 当前用户基础信息
     */
    @GetMapping("/me")
    public ApiResponse<UserProfileResponse> me(Authentication authentication) {
        AuthenticatedUser user = (AuthenticatedUser) authentication.getPrincipal();
        return ApiResponse.success(new UserProfileResponse(user.userId(), user.displayName()));
    }

    /**
     * 删除当前 Redis 会话，使当前 JWT 立即失效。
     *
     * @param authentication Spring Security 已认证信息
     * @return 注销结果
     */
    @PostMapping("/logout")
    @OperationLog(module = "安全认证", type = OperationType.LOGOUT, desc = "退出登录",
            targetType = "SysUser", includeRequest = false)
    public ApiResponse<Void> logout(Authentication authentication) {
        AuthenticatedUser user = (AuthenticatedUser) authentication.getPrincipal();
        redisLoginSessionService.removeSession(user.jti());
        LOGGER.info("退出登录 userId={}", user.userId());
        return ApiResponse.success(null);
    }
}
