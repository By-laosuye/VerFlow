package com.laosuye.verflow.modules.delivery.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.application.service.ApplicationService;
import com.laosuye.verflow.modules.delivery.dto.ApplicationSourceConfigRequest;
import com.laosuye.verflow.modules.delivery.dto.ApplicationSourceConfigResponse;
import com.laosuye.verflow.modules.delivery.entity.ApplicationSourceConfig;
import com.laosuye.verflow.modules.delivery.mapper.ApplicationSourceConfigMapper;
import jakarta.annotation.Resource;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 应用 Git 代码来源配置服务，负责受控仓库地址与默认分支校验。
 *
 * @author laosuye
 */
@Service
public class ApplicationSourceConfigService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApplicationSourceConfigService.class);
    /** 兼容公司内网 GitLab 等仅提供 HTTP 的部署环境,同时保留 HTTPS 校验。 */
    private static final Pattern HTTP_REPOSITORY_PATTERN = Pattern.compile("^https?://[^\\s\\r\\n]+(?:\\.git)?$");
    private static final Pattern SSH_REPOSITORY_PATTERN = Pattern.compile(
            "^(?:ssh://[^\\s@/]+@[^\\s/:]+(?::[0-9]{1,5})?/[A-Za-z0-9._/-]+|[A-Za-z0-9._-]+@[^\\s:]+:[A-Za-z0-9._/-]+)(?:\\.git)?$");
    private static final Pattern BRANCH_PATTERN = Pattern.compile("^(?!.*(?:\\.\\.|[\\s\\r\\n\\u0000;&|`$]))[A-Za-z0-9][A-Za-z0-9._/-]{0,127}$");

    @Resource
    private ApplicationSourceConfigMapper applicationSourceConfigMapper;

    @Autowired
    private ApplicationService applicationService;

    @Autowired
    private GitCredentialService gitCredentialService;

    /** 查询指定应用的代码来源；未配置时返回空数据。 */
    public ApplicationSourceConfigResponse getByApplicationId(Long applicationId) {
        applicationService.getRequiredApplication(applicationId);
        ApplicationSourceConfig config = applicationSourceConfigMapper.selectOne(Wrappers.<ApplicationSourceConfig>lambdaQuery()
                .eq(ApplicationSourceConfig::getApplicationId, applicationId));
        return config == null ? null : toResponse(config);
    }

    /** 获取已保存的应用代码来源，供分支读取、提交查询和连通性测试等受控流程复用。 */
    public ApplicationSourceConfig getRequiredSourceConfig(Long applicationId) {
        applicationService.getRequiredApplication(applicationId);
        ApplicationSourceConfig config = applicationSourceConfigMapper.selectOne(Wrappers.<ApplicationSourceConfig>lambdaQuery()
                .eq(ApplicationSourceConfig::getApplicationId, applicationId));
        if (config == null) {
            throw new IllegalArgumentException("请先在“应用代码与构建配置”中保存该应用的代码来源配置");
        }
        return config;
    }

    /** 新建或修改应用唯一的代码来源配置。 */
    @Transactional(rollbackFor = Exception.class)
    public ApplicationSourceConfigResponse save(Long applicationId, ApplicationSourceConfigRequest request) {
        applicationService.getRequiredApplication(applicationId);
        validateRequest(request);
        if (request.gitCredentialId() != null) {
            // 仅校验凭证存在且启用；凭证类型与仓库协议的匹配交由分支查询和连通性测试按协议自适应处理。
            gitCredentialService.getRequiredEnabledCredential(request.gitCredentialId());
        }
        ApplicationSourceConfig config = applicationSourceConfigMapper.selectOne(Wrappers.<ApplicationSourceConfig>lambdaQuery()
                .eq(ApplicationSourceConfig::getApplicationId, applicationId));
        if (config == null) {
            config = new ApplicationSourceConfig();
            config.setApplicationId(applicationId);
            applyRequest(config, request);
            applicationSourceConfigMapper.insert(config);
            LOGGER.info("新增应用代码来源 applicationId={} repositoryUrl={}", applicationId, config.getRepositoryUrl());
        } else {
            applyRequest(config, request);
            applicationSourceConfigMapper.updateById(config);
            LOGGER.info("修改应用代码来源 applicationId={} repositoryUrl={}", applicationId, config.getRepositoryUrl());
        }
        return toResponse(config);
    }

    private void applyRequest(ApplicationSourceConfig config, ApplicationSourceConfigRequest request) {
        config.setRepositoryUrl(request.repositoryUrl().trim());
        config.setGitCredentialId(request.gitCredentialId());
        config.setDefaultBranch(request.defaultBranch().trim());
        config.setRemark(normalizeOptionalText(request.remark()));
    }

    private void validateRequest(ApplicationSourceConfigRequest request) {
        String repositoryUrl = request.repositoryUrl().trim();
        if (!HTTP_REPOSITORY_PATTERN.matcher(repositoryUrl).matches()
                && !SSH_REPOSITORY_PATTERN.matcher(repositoryUrl).matches()) {
            throw new IllegalArgumentException("Git仓库地址仅支持HTTP(S)或SSH地址");
        }
        if (!BRANCH_PATTERN.matcher(request.defaultBranch().trim()).matches()) {
            throw new IllegalArgumentException("默认分支格式非法");
        }
    }

    private ApplicationSourceConfigResponse toResponse(ApplicationSourceConfig config) {
        return new ApplicationSourceConfigResponse(config.getId(), config.getApplicationId(), config.getRepositoryUrl(),
                config.getGitCredentialId(), config.getDefaultBranch(), config.getRemark());
    }

    private String normalizeOptionalText(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
