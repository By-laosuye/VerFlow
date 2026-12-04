package com.laosuye.verflow.common.crypto;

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
 * 敏感信息 AES-GCM 加解密服务，供数据库密码、Git 凭证、AI 接口密钥等场景共用。
 * 密钥按 VERFLOW_SECRET_KEY、VERFLOW_DATABASE_SECRET_KEY、VERFLOW_HOST_SECRET_KEY 顺序回退读取，
 * 后两者是为兼容既有部署保留的旧键，保证历史密文继续可解。
 * 密钥派生方式与密文格式（密文:初始化向量）保持不变，不得随意调整，否则已有密文将无法解密。
 *
 * @author laosuye
 */
@Service
public class SecretCryptoService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH = 128;
    private static final int AES_256_KEY_LENGTH = 32;
    private static final String CIPHER_SEPARATOR = ":";

    /** 部署环境注入的通用加密密钥，优先使用新键，未配置时回退到既有数据库或主机密钥。 */
    @Value("${verflow.secret-key:${verflow.database.secret-key:${verflow.host.secret-key:}}}")
    private String secretValue;

    /** 安全随机数生成器，每次加密生成独立初始化向量。 */
    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * 判断当前部署是否已提供可用的加密密钥。
     * 配置页据此提前提示，避免用户填完密钥点保存时才收到异常。
     *
     * @return 已配置且长度满足派生要求时返回 true
     */
    public boolean isConfigured() {
        return secretValue != null && secretValue.getBytes(StandardCharsets.UTF_8).length >= AES_256_KEY_LENGTH;
    }

    /**
     * 加密敏感明文，返回可直接入库的组合字符串。
     *
     * @param plainText 敏感明文
     * @return 密文与初始化向量，以冒号分隔
     */
    public String encrypt(String plainText) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, getSecretKey(), new GCMParameterSpec(TAG_LENGTH, iv));
            byte[] cipherText = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(cipherText) + CIPHER_SEPARATOR
                    + Base64.getEncoder().encodeToString(iv);
        } catch (Exception exception) {
            throw new IllegalStateException("敏感信息加密失败", exception);
        }
    }

    /**
     * 解密入库的组合字符串。
     *
     * @param stored 密文与初始化向量
     * @return 敏感明文，仅在建立连接或调用外部服务时使用
     */
    public String decrypt(String stored) {
        if (stored == null || !stored.contains(CIPHER_SEPARATOR)) {
            throw new IllegalStateException("敏感信息密文格式非法，请重新保存该配置");
        }
        String[] parts = stored.split(CIPHER_SEPARATOR, 2);
        try {
            byte[] iv = Base64.getDecoder().decode(parts[1]);
            if (iv.length != IV_LENGTH) {
                throw new IllegalStateException("敏感信息初始化向量非法");
            }
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, getSecretKey(), new GCMParameterSpec(TAG_LENGTH, iv));
            byte[] plainText = cipher.doFinal(Base64.getDecoder().decode(parts[0]));
            return new String(plainText, StandardCharsets.UTF_8);
        } catch (IllegalStateException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("敏感信息解密失败，请检查加密密钥配置", exception);
        }
    }

    /** 使用部署提供的随机字符串派生 AES-256 密钥，派生方式必须与历史实现保持一致。 */
    private SecretKey getSecretKey() {
        if (secretValue == null || secretValue.isBlank()) {
            throw new IllegalStateException(
                    "未配置敏感信息加密密钥，请设置 VERFLOW_SECRET_KEY 或 VERFLOW_HOST_SECRET_KEY");
        }
        try {
            byte[] source = secretValue.getBytes(StandardCharsets.UTF_8);
            if (source.length < AES_256_KEY_LENGTH) {
                throw new IllegalStateException("敏感信息加密密钥长度不足，至少需要 32 字节随机字符串");
            }
            byte[] key = MessageDigest.getInstance("SHA-256").digest(source);
            return new SecretKeySpec(key, "AES");
        } catch (IllegalStateException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("敏感信息加密密钥初始化失败", exception);
        }
    }
}
