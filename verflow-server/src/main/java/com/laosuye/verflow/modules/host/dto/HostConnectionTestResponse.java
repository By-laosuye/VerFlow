package com.laosuye.verflow.modules.host.dto;

/**
 * SSH 连通性测试结果，不包含任何敏感认证信息。
 *
 * @param success 是否连接和认证成功
 * @param message 脱敏结果说明
 * @author laosuye
 */
public record HostConnectionTestResponse(boolean success, String message) {
}
