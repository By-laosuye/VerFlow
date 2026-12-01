package com.laosuye.verflow.modules.system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 构建运行环境全局配置保存或目录检测请求。
 *
 * @param workspaceRoot 平台服务端本机的构建临时根目录
 * @author laosuye
 */
public record BuildRuntimeConfigRequest(
        @NotBlank(message = "构建临时根目录不能为空")
        @Size(max = 512, message = "构建临时根目录不能超过512个字符")
        String workspaceRoot) {
}
