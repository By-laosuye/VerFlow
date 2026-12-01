package com.laosuye.verflow.modules.application.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.modules.application.dto.ApplicationRequest;
import com.laosuye.verflow.modules.application.dto.ApplicationResponse;
import com.laosuye.verflow.modules.application.entity.Application;
import com.laosuye.verflow.modules.application.mapper.ApplicationMapper;
import jakarta.annotation.Resource;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 应用基础信息管理服务，负责应用编码唯一性和应用类型校验。
 *
 * @author laosuye
 */
@Service
public class ApplicationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ApplicationService.class);
    /** Git 仓库允许的 HTTP(S) 与 SSH 地址格式。 */
    private static final Pattern HTTP_REPOSITORY_PATTERN = Pattern.compile("^https?://[^\\s\\r\\n]+(?:\\.git)?$");
    private static final Pattern SSH_REPOSITORY_PATTERN = Pattern.compile(
            "^(?:ssh://[^\\s@/]+@[^\\s/:]+(?::[0-9]{1,5})?/[A-Za-z0-9._/-]+|[A-Za-z0-9._-]+@[^\\s:]+:[A-Za-z0-9._/-]+)(?:\\.git)?$");
    /** 安全相对路径，拒绝绝对路径、父级跳转和命令字符。 */
    private static final Pattern SAFE_RELATIVE_PATH = Pattern.compile("^(?![\\\\/])(?!.*(?:\\.\\.|[\\r\\n\\u0000;&|`$]))[A-Za-z0-9._*\\\\/-]+$");
    /** 安全包文件名，拒绝路径与命令字符。 */
    private static final Pattern SAFE_ARTIFACT_NAME = Pattern.compile("^(?!.*(?:\\.\\.|[\\r\\n\\u0000/\\\\;&|`$]))[A-Za-z0-9._${}-]{1,255}$");

    /** 应用数据访问对象。 */
    @Resource
    private ApplicationMapper applicationMapper;

    /** 按应用编码或名称分页查询应用。 */
    public PageResponse<ApplicationResponse> page(String keyword, long pageNo, long pageSize) {
        Page<Application> page = new Page<>(pageNo, pageSize);
        String normalizedKeyword = normalizeOptionalText(keyword);
        IPage<Application> result = applicationMapper.selectPage(page, Wrappers.<Application>lambdaQuery()
                .and(normalizedKeyword != null, wrapper -> wrapper
                        .like(Application::getApplicationCode, normalizedKeyword)
                        .or()
                        .like(Application::getApplicationName, normalizedKeyword))
                .orderByAsc(Application::getApplicationCode));
        return new PageResponse<>(result.getRecords().stream().map(this::toResponse).toList(),
                result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 新增应用基础信息。 */
    @Transactional(rollbackFor = Exception.class)
    public ApplicationResponse create(ApplicationRequest request) {
        String applicationCode = request.applicationCode().trim();
        ensureApplicationCodeAvailable(applicationCode, null);
        Application application = new Application();
        applyRequest(application, request, true);
        applicationMapper.insert(application);
        LOGGER.info("新增应用 applicationId={} applicationCode={}", application.getId(), application.getApplicationCode());
        return toResponse(application);
    }

    /** 修改应用基础信息；应用编码一旦创建不得变更。 */
    @Transactional(rollbackFor = Exception.class)
    public ApplicationResponse update(Long id, ApplicationRequest request) {
        Application application = getRequiredApplication(id);
        if (!application.getApplicationCode().equals(request.applicationCode().trim())) {
            throw new IllegalArgumentException("应用编码创建后不允许修改");
        }
        applyRequest(application, request, false);
        applicationMapper.updateById(application);
        LOGGER.info("修改应用 applicationId={} applicationCode={}", application.getId(), application.getApplicationCode());
        return toResponse(application);
    }

    /** 逻辑删除应用；后续构建、制品和发布模块接入后增加引用校验。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        Application application = getRequiredApplication(id);
        applicationMapper.deleteById(id);
        LOGGER.info("删除应用 applicationId={} applicationCode={}", application.getId(), application.getApplicationCode());
    }

    /** 获取存在且未逻辑删除的应用，供后续模块复用。 */
    public Application getRequiredApplication(Long id) {
        Application application = applicationMapper.selectById(id);
        if (application == null) {
            throw new IllegalArgumentException("应用不存在或已删除");
        }
        return application;
    }

    /** 将请求字段写入实体，修改时保留不可变的应用编码。 */
    private void applyRequest(Application application, ApplicationRequest request, boolean creating) {
        if (creating) {
            application.setApplicationCode(request.applicationCode().trim());
        }
        application.setApplicationName(request.applicationName().trim());
        application.setApplicationType(request.applicationType());
        application.setRepositoryUrl(normalizeRepositoryUrl(request.repositoryUrl()));
        application.setArtifactSourcePath(normalizeArtifactSourcePath(request.artifactSourcePath()));
        application.setArtifactNameRule(normalizeArtifactNameRule(request.artifactNameRule()));
        application.setRemark(normalizeOptionalText(request.remark()));
    }

    /** 校验逻辑未删除范围内的应用编码唯一。 */
    private void ensureApplicationCodeAvailable(String applicationCode, Long excludedId) {
        Long count = applicationMapper.selectCount(Wrappers.<Application>lambdaQuery()
                .eq(Application::getApplicationCode, applicationCode)
                .ne(excludedId != null, Application::getId, excludedId));
        if (count != null && count > 0) {
            throw new IllegalArgumentException("应用编码已存在");
        }
    }

    /** 转换为接口返回数据。 */
    private ApplicationResponse toResponse(Application application) {
        return new ApplicationResponse(
                application.getId(), application.getApplicationCode(), application.getApplicationName(),
                application.getApplicationType(), application.getRepositoryUrl(), application.getArtifactSourcePath(),
                application.getArtifactNameRule(), application.getRemark());
    }

    /** 规范应用默认仓库地址；为空时表示由各环境打包配置单独维护。 */
    private String normalizeRepositoryUrl(String value) {
        String repositoryUrl = normalizeOptionalText(value);
        if (repositoryUrl == null) {
            return null;
        }
        if (!HTTP_REPOSITORY_PATTERN.matcher(repositoryUrl).matches()
                && !SSH_REPOSITORY_PATTERN.matcher(repositoryUrl).matches()) {
            throw new IllegalArgumentException("Git仓库地址仅支持HTTP(S)或SSH地址");
        }
        return repositoryUrl;
    }

    /** 规范应用默认产物路径；为空时由各环境打包配置单独维护。 */
    private String normalizeArtifactSourcePath(String value) {
        String artifactSourcePath = normalizeOptionalText(value);
        if (artifactSourcePath == null) {
            return null;
        }
        if (!SAFE_RELATIVE_PATH.matcher(artifactSourcePath).matches() || artifactSourcePath.contains("**")) {
            throw new IllegalArgumentException("产物路径必须是安全的相对路径，且仅允许文件名段使用单个通配符");
        }
        return artifactSourcePath;
    }

    /** 规范应用默认包文件名；为空时由各环境打包配置单独维护。 */
    private String normalizeArtifactNameRule(String value) {
        String artifactNameRule = normalizeOptionalText(value);
        if (artifactNameRule == null) {
            return null;
        }
        if (!SAFE_ARTIFACT_NAME.matcher(artifactNameRule).matches()) {
            throw new IllegalArgumentException("包文件名包含非法字符");
        }
        return artifactNameRule;
    }

    /** 规范可为空的备注字段。 */
    private String normalizeOptionalText(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
