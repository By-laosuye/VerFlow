package com.laosuye.verflow.modules.system.dto;

/**
 * 构建运行环境全局配置返回数据。
 *
 * @param workspaceRoot 已保存的构建临时根目录，未配置时为空
 * @param buildJavaHome 已保存的构建 JDK 安装目录，未配置时为空；空值表示构建执行沿用服务进程自身的 JAVA_HOME
 * @param noteMaxCommits 生成发布说明时最多分析的提交条数
 * @author laosuye
 */
public record BuildRuntimeConfigResponse(
        String workspaceRoot,
        String buildJavaHome,
        Integer noteMaxCommits) {
}
