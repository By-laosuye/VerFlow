package com.laosuye.verflow.config;

/**
 * JWT 完成签名和 Redis 会话校验后的当前用户信息。
 *
 * @author laosuye
 */
public record AuthenticatedUser(Long userId, String jti, String displayName) {
}
