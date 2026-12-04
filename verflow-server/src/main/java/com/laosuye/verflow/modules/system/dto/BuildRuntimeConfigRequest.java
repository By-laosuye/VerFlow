package com.laosuye.verflow.modules.system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 构建运行环境全局配置保存或目录检测请求。
 *
 * @param workspaceRoot 平台服务端本机的构建临时根目录
 * @param buildJavaHome 平台执行打包时使用的 JDK 安装目录绝对路径，可为空；为空表示沿用服务进程自身的 JAVA_HOME
 * @author laosuye
 */
public record BuildRuntimeConfigRequest(
        @NotBlank(message = "构建临时根目录不能为空")
        @Size(max = 512, message = "构建临时根目录不能超过512个字符")
        String workspaceRoot,
        @Size(max = 512, message = "构建 JDK 路径不能超过512个字符")
        String buildJavaHome) {
}
