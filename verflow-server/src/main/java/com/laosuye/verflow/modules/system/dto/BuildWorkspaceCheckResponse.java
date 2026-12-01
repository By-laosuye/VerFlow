package com.laosuye.verflow.modules.system.dto;

/**
 * 构建临时根目录可用性检测返回数据。
 *
 * @param workspaceRoot 已校验的规范化绝对路径
 * @param message 检测结果说明
 * @author laosuye
 */
public record BuildWorkspaceCheckResponse(String workspaceRoot, String message) {
}
