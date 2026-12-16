package com.laosuye.verflow.modules.system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 修改本人密码请求。当前密码用于校验操作人身份，新密码只保存 BCrypt 哈希。
 *
 * @param oldPassword 当前密码明文，后端用 BCrypt 校验
 * @param newPassword 新密码明文，6~100 位，后端只保存 BCrypt 哈希
 * @author laosuye
 */
public record ChangePasswordRequest(
        @NotBlank(message = "请输入当前密码")
        String oldPassword,
        @NotBlank(message = "请输入新密码")
        @Size(min = 6, max = 100, message = "密码长度需在 6~100 位之间")
        String newPassword) {
}
