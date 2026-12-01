package com.laosuye.verflow.modules.database.service;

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
 * 数据库密码 AES-GCM 加解密服务。
 * 密钥优先读取 VERFLOW_DATABASE_SECRET_KEY，未配置时回退到主机登录信息密钥，
 * 避免同一套部署环境为了新模块再维护第二份密钥。
 *
 * @author laosuye
 */
@Service
public class DatabaseSecretCryptoService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH = 128;
    private static final int AES_256_KEY_LENGTH = 32;
    private static final String CIPHER_SEPARATOR = ":";

    /** 部署环境注入的数据库密码加密密钥，允许回退到主机密钥。 */
    @Value("${verflow.database.secret-key:${verflow.host.secret-key:}}")
    private String secretValue;

    /** 安全随机数生成器，每次加密生成独立初始化向量。 */
    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * 加密数据库密码，返回可直接入库的组合字符串。
     *
     * @param plainText 密码明文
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
            throw new IllegalStateException("数据库密码加密失败", exception);
        }
    }

    /**
     * 解密入库的组合字符串。
     *
     * @param stored 密文与初始化向量
     * @return 密码明文，仅在建立数据库连接时使用
     */
    public String decrypt(String stored) {
        if (stored == null || !stored.contains(CIPHER_SEPARATOR)) {
            throw new IllegalStateException("数据库密码密文格式非法，请重新保存该数据库配置");
        }
        String[] parts = stored.split(CIPHER_SEPARATOR, 2);
        try {
            byte[] iv = Base64.getDecoder().decode(parts[1]);
            if (iv.length != IV_LENGTH) {
                throw new IllegalStateException("数据库密码初始化向量非法");
            }
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, getSecretKey(), new GCMParameterSpec(TAG_LENGTH, iv));
            byte[] plainText = cipher.doFinal(Base64.getDecoder().decode(parts[0]));
            return new String(plainText, StandardCharsets.UTF_8);
        } catch (IllegalStateException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("数据库密码解密失败，请检查加密密钥配置", exception);
        }
    }

    /** 使用部署提供的随机字符串派生 AES-256 密钥。 */
    private SecretKey getSecretKey() {
        if (secretValue == null || secretValue.isBlank()) {
            throw new IllegalStateException("未配置数据库密码加密密钥，请设置 VERFLOW_DATABASE_SECRET_KEY 或 VERFLOW_HOST_SECRET_KEY");
        }
        try {
            byte[] source = secretValue.getBytes(StandardCharsets.UTF_8);
            if (source.length < AES_256_KEY_LENGTH) {
                throw new IllegalStateException("数据库密码加密密钥长度不足，至少需要 32 字节随机字符串");
            }
            byte[] key = MessageDigest.getInstance("SHA-256").digest(source);
            return new SecretKeySpec(key, "AES");
        } catch (IllegalStateException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("数据库密码加密密钥初始化失败", exception);
        }
    }
}
