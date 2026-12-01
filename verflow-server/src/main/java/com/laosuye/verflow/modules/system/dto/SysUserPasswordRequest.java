package com.laosuye.verflow.modules.system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 重置用户密码请求。
 *
 * @param password 新密码明文，至少 6 位，后端只保存 BCrypt 哈希
 * @author laosuye
 */
public record SysUserPasswordRequest(
        @NotBlank(message = "请输入新密码")
        @Size(min = 6, max = 100, message = "密码长度需在 6~100 位之间")
        String password) {
}
