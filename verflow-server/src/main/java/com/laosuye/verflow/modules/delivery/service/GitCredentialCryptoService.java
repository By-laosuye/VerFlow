package com.laosuye.verflow.modules.delivery.service;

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
 * Git 密码与私钥的 AES-GCM 加解密服务。
 * Git 凭证使用独立部署密钥，禁止与主机登录信息共用密钥。
 *
 * @author laosuye
 */
@Service
public class GitCredentialCryptoService {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH = 128;
    private static final int AES_256_KEY_LENGTH = 32;

    /** 从部署环境读取的 Git 凭证加密密钥。 */
    @Value("${verflow.git.secret-key:}")
    private String secretValue;

    /** 每次加密使用独立随机初始化向量。 */
    private final SecureRandom secureRandom = new SecureRandom();

    /** 加密仅在当前调用栈存在的 Git 敏感内容。 */
    public EncryptedSecret encrypt(String plainText) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            secureRandom.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, getSecretKey(), new GCMParameterSpec(TAG_LENGTH, iv));
            byte[] cipherText = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            return new EncryptedSecret(Base64.getEncoder().encodeToString(cipherText), Base64.getEncoder().encodeToString(iv));
        } catch (Exception exception) {
            throw new IllegalStateException("Git凭证加密失败", exception);
        }
    }

    /** 仅供后续受控 Git 拉取服务解密使用，禁止用于接口响应和日志。 */
    public String decrypt(String cipherText, String encodedIv) {
        try {
            byte[] iv = Base64.getDecoder().decode(encodedIv);
            if (iv.length != IV_LENGTH) {
                throw new IllegalArgumentException("Git凭证初始化向量非法");
            }
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, getSecretKey(), new GCMParameterSpec(TAG_LENGTH, iv));
            return new String(cipher.doFinal(Base64.getDecoder().decode(cipherText)), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Git凭证解密失败", exception);
        }
    }

    /** 由部署注入的随机字符串派生 AES-256 密钥，不允许默认值。 */
    private SecretKey getSecretKey() {
        if (secretValue == null || secretValue.isBlank()) {
            throw new IllegalStateException("未配置Git凭证加密密钥，请设置 VERFLOW_GIT_SECRET_KEY");
        }
        try {
            byte[] source = secretValue.getBytes(StandardCharsets.UTF_8);
            if (source.length < AES_256_KEY_LENGTH) {
                throw new IllegalStateException("Git凭证加密密钥长度不足，至少需要32字节随机字符串");
            }
            return new SecretKeySpec(MessageDigest.getInstance("SHA-256").digest(source), "AES");
        } catch (IllegalStateException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalStateException("Git凭证加密密钥初始化失败", exception);
        }
    }

    /** 加密结果仅可在 Service 内部传递。 */
    public record EncryptedSecret(String cipherText, String iv) {
    }
}
