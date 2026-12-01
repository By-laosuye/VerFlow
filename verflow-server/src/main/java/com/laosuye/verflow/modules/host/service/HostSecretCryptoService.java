package com.laosuye.verflow.modules.host.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 主机登录密码与私钥的 AES-GCM 加解密服务。
 * 加密密钥仅允许通过部署环境变量注入，禁止写入业务配置或代码库。
 *
 * @author laosuye
 */
@Service
public class HostSecretCryptoService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH = 128;
    private static final int AES_256_KEY_LENGTH = 32;

    /** 从部署环境读取的主机登录信息加密密钥原文。 */
    @Value("${verflow.host.secret-key:}")
    private String secretValue;

    /** 安全随机数生成器，用于生成每次加密独立的初始化向量。 */
    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * 加密登录敏感内容。
     *
     * @param plainText 密码或私钥明文，仅在当前调用栈内短暂存在
     * @return 密文与初始化向量
     */
    public EncryptedSecret encrypt(String plainText) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, getSecretKey(), new GCMParameterSpec(TAG_LENGTH, iv));
            byte[] cipherText = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            return new EncryptedSecret(
                    Base64.getEncoder().encodeToString(cipherText),
                    Base64.getEncoder().encodeToString(iv));
        } catch (Exception exception) {
            throw new IllegalStateException("主机登录信息加密失败", exception);
        }
    }

    /**
     * 解密登录敏感内容，仅供 SSH 测试和后续受控发布流程使用。
     *
     * @param cipherText Base64 编码密文
     * @param encodedIv Base64 编码初始化向量
     * @return 密码或私钥明文
     */
    public String decrypt(String cipherText, String encodedIv) {
        try {
            byte[] iv = Base64.getDecoder().decode(encodedIv);
            if (iv.length != IV_LENGTH) {
                throw new IllegalArgumentException("主机登录信息初始化向量非法");
            }
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, getSecretKey(), new GCMParameterSpec(TAG_LENGTH, iv));
            byte[] plainText = cipher.doFinal(Base64.getDecoder().decode(cipherText));
            return new String(plainText, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("主机登录信息解密失败", exception);
        }
    }

    /**
     * 使用部署提供的随机字符串派生 AES-256 密钥。
     * 不提供默认值，避免不同环境使用相同密钥导致主机登录信息泄露。
     */
    private SecretKey getSecretKey() {
        if (secretValue == null || secretValue.isBlank()) {
            throw new IllegalStateException("未配置主机登录信息加密密钥，请设置 VERFLOW_HOST_SECRET_KEY");
        }
        try {
            byte[] source = secretValue.getBytes(StandardCharsets.UTF_8);
            if (source.length < AES_256_KEY_LENGTH) {
                throw new IllegalStateException("主机登录信息加密密钥长度不足，至少需要 32 字节随机字符串");
            }
            byte[] key = MessageDigest.getInstance("SHA-256").digest(source);
            return new SecretKeySpec(key, "AES");
        } catch (IllegalStateException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("主机登录信息加密密钥初始化失败", exception);
        }
    }

    /**
     * 加密结果承载对象，禁止用于接口响应或日志输出。
     *
     * @param cipherText Base64 编码密文
     * @param iv Base64 编码初始化向量
     */
    public record EncryptedSecret(String cipherText, String iv) {
    }
}
