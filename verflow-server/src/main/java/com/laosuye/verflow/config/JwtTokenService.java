package com.laosuye.verflow.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import javax.crypto.SecretKey;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 负责 JWT 的签发和验签，签名密钥仅从部署配置读取。
 *
 * @author laosuye
 */
@Service
public class JwtTokenService {

    private static final int MINIMUM_HMAC_KEY_LENGTH = 32;

    /** JWT HMAC 签名密钥原文，由部署环境提供且禁止记录。 */
    @Value("${verflow.auth.jwt-secret:}")
    private String signingSecret;

    /** Access Token 的有效期秒数。 */
    @Value("${verflow.auth.access-token-expire-seconds:7200}")
    private long accessTokenExpireSeconds;

    /**
     * 签发包含用户最小身份信息的 JWT。
     *
     * @param userId 用户主键
     * @param displayName 用户显示名称
     * @return 已签发的令牌信息
     */
    public IssuedToken issue(Long userId, String displayName) {
        Instant issuedAt = Instant.now();
        Instant expiresAt = issuedAt.plusSeconds(getAccessTokenExpireSeconds());
        String jti = UUID.randomUUID().toString();
        String accessToken = Jwts.builder()
                .subject(userId.toString())
                .id(jti)
                .claim("name", displayName)
                .issuedAt(Date.from(issuedAt))
                .expiration(Date.from(expiresAt))
                .signWith(getSigningKey())
                .compact();
        return new IssuedToken(accessToken, jti, expiresAt);
    }

    /**
     * 验证签名和有效期，并提取认证所需声明。
     *
     * @param accessToken Authorization 请求头中的 JWT
     * @return 已校验的 Token 声明
     * @throws JwtException Token 非法、签名不匹配或已过期时抛出
     */
    public TokenClaims parse(String accessToken) {
        Claims claims = Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(accessToken)
                .getPayload();
        try {
            Long userId = Long.valueOf(claims.getSubject());
            String jti = claims.getId();
            String displayName = claims.get("name", String.class);
            if (userId <= 0 || jti == null || jti.isBlank() || displayName == null || displayName.isBlank()) {
                throw new JwtException("JWT 声明不完整");
            }
            return new TokenClaims(userId, jti, displayName);
        } catch (NumberFormatException exception) {
            throw new JwtException("JWT 用户标识非法", exception);
        }
    }

    /** 获取已校验的 Access Token 有效期。 */
    private long getAccessTokenExpireSeconds() {
        if (accessTokenExpireSeconds <= 0) {
            throw new IllegalStateException("JWT 有效期配置非法");
        }
        return accessTokenExpireSeconds;
    }

    /** 读取并校验 HMAC 签名密钥的 UTF-8 字节长度。 */
    private SecretKey getSigningKey() {
        if (signingSecret == null || signingSecret.isBlank()) {
            throw new IllegalStateException("未配置 JWT 签名密钥");
        }
        byte[] secret = signingSecret.getBytes(StandardCharsets.UTF_8);
        if (secret.length < MINIMUM_HMAC_KEY_LENGTH) {
            throw new IllegalStateException("JWT 签名密钥长度不足，至少需要 32 字节随机字符串");
        }
        return Keys.hmacShaKeyFor(secret);
    }

    /** 已签发令牌的内部信息，禁止记录完整 Token。 */
    public record IssuedToken(String accessToken, String jti, Instant expiresAt) {
    }

    /** JWT 验签后用于建立认证上下文的最小声明。 */
    public record TokenClaims(Long userId, String jti, String displayName) {
    }
}
