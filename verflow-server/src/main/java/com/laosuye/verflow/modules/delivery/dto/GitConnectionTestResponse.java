package com.laosuye.verflow.modules.delivery.dto;

/**
 * Git 仓库连通性测试结果，不包含用户名、密码、私钥或底层网络异常。
 *
 * @param success 是否成功连接并完成认证
 * @param message 脱敏结果说明
 * @author laosuye
 */
public record GitConnectionTestResponse(boolean success, String message) {
}
