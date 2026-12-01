package com.laosuye.verflow.modules.system.dto;

import java.time.Instant;

/**
 * 密码校验成功后返回的访问令牌信息。
 *
 * @author laosuye
 */
public record LoginResponse(String accessToken, Instant expiresAt, Long userId, String displayName) {
}
