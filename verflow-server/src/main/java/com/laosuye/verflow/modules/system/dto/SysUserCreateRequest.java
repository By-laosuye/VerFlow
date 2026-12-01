package com.laosuye.verflow.modules.system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 新增系统用户请求。
 *
 * @param username 登录账号，字母数字下划线中划线，3~32 位
 * @param password 登录密码明文，至少 6 位，后端只保存 BCrypt 哈希
 * @param displayName 用户名称
 * @author laosuye
 */
public record SysUserCreateRequest(
        @NotBlank(message = "请输入登录账号")
        @Pattern(regexp = "^[A-Za-z0-9_-]{3,32}$", message = "登录账号仅支持字母、数字、下划线和中划线，长度 3~32 位")
        String username,
        @NotBlank(message = "请输入登录密码")
        @Size(min = 6, max = 100, message = "密码长度需在 6~100 位之间")
        String password,
        @NotBlank(message = "请输入用户名称")
        @Size(max = 64, message = "用户名称不能超过 64 位")
        String displayName) {
}
