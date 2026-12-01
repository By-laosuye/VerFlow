package com.laosuye.verflow.modules.database.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 脚本状态重置请求。
 *
 * @param reason 重置原因，强制留痕
 * @author laosuye
 */
public record DbScriptResetRequest(
        @NotBlank(message = "重置原因不能为空")
        @Size(max = 255, message = "重置原因不能超过255个字符")
        String reason) {
}
