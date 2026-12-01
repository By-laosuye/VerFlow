package com.laosuye.verflow.config;

import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 管理 JWT 对应的 Redis 登录会话，实现 Token 的即时注销与失效校验。
 *
 * @author laosuye
 */
@Service
public class RedisLoginSessionService {

    private static final String SESSION_KEY_PREFIX = "verflow:auth:session:";

    /** Redis 字符串操作模板。 */
    @Autowired
    private StringRedisTemplate stringRedisTemplate;

    /**
     * 创建会话，仅保存用户主键，不保存完整 JWT。
     *
     * @param jti JWT 唯一标识
     * @param userId 用户主键
     * @param expiresAt JWT 到期时间
     */
    public void createSession(String jti, Long userId, Instant expiresAt) {
        Duration ttl = Duration.between(Instant.now(), expiresAt);
        if (ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("登录会话有效期非法");
        }
        stringRedisTemplate.opsForValue().set(buildSessionKey(jti), userId.toString(), ttl);
    }

    /**
     * 校验 JWT 对应的会话仍存在且属于同一用户。
     *
     * @param jti JWT 唯一标识
     * @param userId JWT 中的用户主键
     * @return 会话存在且用户一致时返回 {@code true}
     */
    public boolean isSessionActive(String jti, Long userId) {
        String sessionUserId = stringRedisTemplate.opsForValue().get(buildSessionKey(jti));
        return userId.toString().equals(sessionUserId);
    }

    /**
     * 删除当前会话，使对应 JWT 立即失效。
     *
     * @param jti JWT 唯一标识
     */
    public void removeSession(String jti) {
        stringRedisTemplate.delete(buildSessionKey(jti));
    }

    /** 构建不可由外部请求直接指定的 Redis 会话键。 */
    private String buildSessionKey(String jti) {
        if (jti == null || jti.isBlank()) {
            throw new IllegalArgumentException("登录会话标识非法");
        }
        return SESSION_KEY_PREFIX + jti;
    }
}
