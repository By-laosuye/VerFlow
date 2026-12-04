package com.laosuye.verflow.modules.system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 构建 JDK 路径检测请求，用于保存前验证目录可用性。
 *
 * @param javaHome 待检测的 JDK 安装目录绝对路径
 * @author laosuye
 */
public record JavaHomeCheckRequest(
        @NotBlank(message = "构建 JDK 路径不能为空")
        @Size(max = 512, message = "构建 JDK 路径不能超过512个字符")
        String javaHome) {
}
