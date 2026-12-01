package com.laosuye.verflow.modules.system.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 多账号登录请求。前端同时提交用户名与密码，由服务端按用户名查库校验。
 *
 * @author laosuye
 */
public record LoginRequest(
        @NotBlank(message = "请输入登录账号") String username,
        @NotBlank(message = "请输入登录密码") String password) {
}
