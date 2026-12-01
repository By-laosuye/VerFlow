package com.laosuye.verflow.modules.delivery.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.modules.delivery.dto.GitCredentialRequest;
import com.laosuye.verflow.modules.delivery.dto.GitCredentialResponse;
import com.laosuye.verflow.modules.delivery.entity.ApplicationSourceConfig;
import com.laosuye.verflow.modules.delivery.entity.GitCredential;
import com.laosuye.verflow.modules.delivery.mapper.ApplicationSourceConfigMapper;
import com.laosuye.verflow.modules.delivery.mapper.GitCredentialMapper;
import jakarta.annotation.Resource;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.Collection;
import org.apache.sshd.common.NamedResource;
import org.apache.sshd.common.util.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Git 凭证维护服务，负责敏感内容加密、引用校验和脱敏返回。
 *
 * @author laosuye
 */
@Service
public class GitCredentialService {

    private static final Logger LOGGER = LoggerFactory.getLogger(GitCredentialService.class);

    @Resource
    private GitCredentialMapper gitCredentialMapper;

    @Resource
    private ApplicationSourceConfigMapper applicationSourceConfigMapper;

    @Autowired
    private GitCredentialCryptoService gitCredentialCryptoService;

    /** 分页查询 Git 凭证，仅返回脱敏数据。 */
    public PageResponse<GitCredentialResponse> page(String keyword, long pageNo, long pageSize) {
        Page<GitCredential> page = new Page<>(pageNo, pageSize);
        String normalizedKeyword = normalizeOptionalText(keyword);
        IPage<GitCredential> result = gitCredentialMapper.selectPage(page, Wrappers.<GitCredential>lambdaQuery()
                .like(normalizedKeyword != null, GitCredential::getCredentialName, normalizedKeyword)
                .orderByAsc(GitCredential::getCredentialName));
        return new PageResponse<>(result.getRecords().stream().map(this::toResponse).toList(),
                result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 查询全部启用凭证，供代码来源配置下拉选择。 */
    public java.util.List<GitCredentialResponse> listEnabled() {
        return gitCredentialMapper.selectList(Wrappers.<GitCredential>lambdaQuery()
                        .eq(GitCredential::getStatus, 1)
                        .orderByAsc(GitCredential::getCredentialName))
                .stream().map(this::toResponse).toList();
    }

    /** 新建 Git 凭证并加密保存敏感内容。 */
    @Transactional(rollbackFor = Exception.class)
    public GitCredentialResponse create(GitCredentialRequest request) {
        validateRequest(request, true);
        String credentialName = request.credentialName().trim();
        ensureCredentialNameAvailable(credentialName, null);
        GitCredential credential = new GitCredential();
        applyRequest(credential, request, true);
        gitCredentialMapper.insert(credential);
        LOGGER.info("新增Git凭证 credentialId={} credentialName={}", credential.getId(), credential.getCredentialName());
        return toResponse(credential);
    }

    /** 修改 Git 凭证；敏感内容为空时保留已有密文。 */
    @Transactional(rollbackFor = Exception.class)
    public GitCredentialResponse update(Long id, GitCredentialRequest request) {
        GitCredential credential = getRequiredCredential(id);
        validateRequest(request, !credential.getCredentialType().equals(request.credentialType().trim()));
        ensureCredentialNameAvailable(request.credentialName().trim(), id);
        applyRequest(credential, request, false);
        gitCredentialMapper.updateById(credential);
        LOGGER.info("修改Git凭证 credentialId={} credentialName={}", credential.getId(), credential.getCredentialName());
        return toResponse(credential);
    }

    /** 删除没有被代码来源引用的 Git 凭证。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        GitCredential credential = getRequiredCredential(id);
        Long referenceCount = applicationSourceConfigMapper.selectCount(Wrappers.<ApplicationSourceConfig>lambdaQuery()
                .eq(ApplicationSourceConfig::getGitCredentialId, id));
        if (referenceCount != null && referenceCount > 0) {
            throw new IllegalArgumentException("Git凭证已被应用代码来源引用，无法删除");
        }
        gitCredentialMapper.deleteById(id);
        LOGGER.info("删除Git凭证 credentialId={} credentialName={}", credential.getId(), credential.getCredentialName());
    }

    /** 获取存在且启用的 Git 凭证，供应用代码来源保存时校验。 */
    public GitCredential getRequiredEnabledCredential(Long id) {
        GitCredential credential = getRequiredCredential(id);
        if (!Integer.valueOf(1).equals(credential.getStatus())) {
            throw new IllegalArgumentException("已停用Git凭证不能被使用");
        }
        return credential;
    }

    /**
     * 仅供受控 Git 连通性测试和后续 Git 拉取流程使用的短暂解密入口。
     * 调用方不得将返回内容写入接口响应、日志、异常信息或任务快照。
     */
    public String decryptSecret(GitCredential credential) {
        return gitCredentialCryptoService.decrypt(credential.getEncryptedSecret(), credential.getSecretIv());
    }

    private GitCredential getRequiredCredential(Long id) {
        GitCredential credential = gitCredentialMapper.selectById(id);
        if (credential == null) {
            throw new IllegalArgumentException("Git凭证不存在或已删除");
        }
        return credential;
    }

    private void applyRequest(GitCredential credential, GitCredentialRequest request, boolean creating) {
        credential.setCredentialName(request.credentialName().trim());
        credential.setCredentialType(request.credentialType().trim());
        credential.setLoginName(normalizeOptionalText(request.loginName()));
        credential.setStatus(request.status());
        credential.setRemark(normalizeOptionalText(request.remark()));
        if (creating || hasText(request.secret())) {
            GitCredentialCryptoService.EncryptedSecret encryptedSecret = gitCredentialCryptoService.encrypt(request.secret());
            credential.setEncryptedSecret(encryptedSecret.cipherText());
            credential.setSecretIv(encryptedSecret.iv());
        }
    }

    private void validateRequest(GitCredentialRequest request, boolean secretRequired) {
        if (secretRequired && !hasText(request.secret())) {
            throw new IllegalArgumentException("Git凭证内容不能为空");
        }
        if ("SSH_PRIVATE_KEY".equals(request.credentialType()) && hasText(request.secret())) {
            validateSshPrivateKey(request.secret());
        }
    }

    /** 在加密持久化前解析 SSH 私钥，拒绝截断、损坏或带口令而平台无法使用的内容。 */
    private void validateSshPrivateKey(String privateKey) {
        try {
            Collection<KeyPair> keyPairs = SecurityUtils.getKeyPairResourceParser().loadKeyPairs(
                    null, NamedResource.ofName("git-private-key"), null,
                    new ByteArrayInputStream(privateKey.getBytes(StandardCharsets.UTF_8)));
            if (keyPairs.isEmpty()) {
                throw new IllegalArgumentException("SSH私钥格式非法，请粘贴完整私钥内容");
            }
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalArgumentException(
                    "SSH私钥格式非法或已设置口令，请粘贴未设置口令的完整私钥内容（支持 RSA、ECDSA、Ed25519）");
        }
    }

    private void ensureCredentialNameAvailable(String credentialName, Long excludedId) {
        Long count = gitCredentialMapper.selectCount(Wrappers.<GitCredential>lambdaQuery()
                .eq(GitCredential::getCredentialName, credentialName)
                .ne(excludedId != null, GitCredential::getId, excludedId));
        if (count != null && count > 0) {
            throw new IllegalArgumentException("Git凭证名称已存在");
        }
    }

    private GitCredentialResponse toResponse(GitCredential credential) {
        return new GitCredentialResponse(credential.getId(), credential.getCredentialName(), credential.getCredentialType(),
                credential.getLoginName(), hasText(credential.getEncryptedSecret()), credential.getStatus(), credential.getRemark());
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String normalizeOptionalText(String value) {
        return hasText(value) ? value.trim() : null;
    }
}
