package com.laosuye.verflow.modules.system.dto;

/**
 * 构建运行环境全局配置返回数据。
 *
 * @param workspaceRoot 已保存的构建临时根目录，未配置时为空
 * @author laosuye
 */
public record BuildRuntimeConfigResponse(String workspaceRoot) {
}
