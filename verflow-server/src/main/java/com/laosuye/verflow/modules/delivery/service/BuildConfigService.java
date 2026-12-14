package com.laosuye.verflow.modules.delivery.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.modules.application.entity.Application;
import com.laosuye.verflow.modules.application.service.ApplicationService;
import com.laosuye.verflow.modules.build.entity.BuildTask;
import com.laosuye.verflow.modules.build.mapper.BuildTaskMapper;
import com.laosuye.verflow.modules.delivery.dto.BuildConfigRequest;
import com.laosuye.verflow.modules.delivery.dto.BuildConfigResponse;
import com.laosuye.verflow.modules.delivery.dto.BuildConfigStepRequest;
import com.laosuye.verflow.modules.delivery.dto.BuildConfigStepResponse;
import com.laosuye.verflow.modules.delivery.entity.BuildConfig;
import com.laosuye.verflow.modules.delivery.entity.BuildConfigStep;
import com.laosuye.verflow.modules.delivery.mapper.BuildConfigMapper;
import com.laosuye.verflow.modules.delivery.mapper.BuildConfigStepMapper;
import com.laosuye.verflow.modules.environment.service.EnvironmentService;
import com.laosuye.verflow.modules.system.service.GlobalConfigService;
import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 应用构建配置服务，负责构建步骤、工作目录和制品规则的受控校验。
 *
 * @author laosuye
 */
@Service
public class BuildConfigService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BuildConfigService.class);
    /** 受控相对路径：兼容 Windows 与 Linux 分隔符，拒绝绝对路径、父级跳转和命令字符。 */
    private static final Pattern SAFE_RELATIVE_PATH = Pattern.compile("^(?![\\\\/])(?!.*(?:\\.\\.|[\\r\\n\\u0000;&|`$]))[A-Za-z0-9._*\\\\/-]+$");
    private static final Pattern SAFE_ARGUMENT = Pattern.compile("^(?!.*[\\r\\n\\u0000;&|`$]).{0,512}$");
    private static final Pattern SAFE_SCRIPT_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._:-]{0,127}$");
    private static final Pattern SAFE_ARTIFACT_NAME = Pattern.compile("^(?!.*(?:\\.\\.|[\\r\\n\\u0000/\\\\;&|`$]))[A-Za-z0-9._${}-]{1,255}$");
    private static final Pattern HTTP_REPOSITORY_PATTERN = Pattern.compile("^https?://[^\\s\\r\\n]+(?:\\.git)?$");
    private static final Pattern SSH_REPOSITORY_PATTERN = Pattern.compile(
            "^(?:ssh://[^\\s@/]+@[^\\s/:]+(?::[0-9]{1,5})?/[A-Za-z0-9._/-]+|[A-Za-z0-9._-]+@[^\\s:]+:[A-Za-z0-9._/-]+)(?:\\.git)?$");
    private static final Set<String> ALLOWED_PLACEHOLDERS = Set.of(
            "${applicationCode}", "${environmentCode}", "${buildDate}", "${taskNo}", "${sourceCommit}");
    /** 会随每次构建变化的占位符,JAR/WAR 部署时按包文件名直接覆盖目标机制品,必须使用固定文件名。 */
    private static final Set<String> VARYING_PLACEHOLDERS = Set.of("${buildDate}", "${taskNo}", "${sourceCommit}");

    @Resource
    private BuildConfigMapper buildConfigMapper;

    @Resource
    private BuildConfigStepMapper buildConfigStepMapper;

    /** 打包任务数据访问对象，用于阻止删除已产生历史快照的构建配置。 */
    @Resource
    private BuildTaskMapper buildTaskMapper;

    @Resource
    private ObjectMapper objectMapper;

    @Autowired
    private ApplicationService applicationService;

    @Autowired
    private EnvironmentService environmentService;

    @Autowired
    private GitCredentialService gitCredentialService;

    /** 全局配置服务，用于校验并规范化构建配置指定的 JDK 路径。 */
    @Autowired
    private GlobalConfigService globalConfigService;

    /** 分页查询构建配置，按应用、环境或状态筛选。 */
    public PageResponse<BuildConfigResponse> page(Long applicationId, Long environmentId, Integer status, long pageNo, long pageSize) {
        Page<BuildConfig> page = new Page<>(pageNo, pageSize);
        IPage<BuildConfig> result = buildConfigMapper.selectPage(page, Wrappers.<BuildConfig>lambdaQuery()
                .eq(applicationId != null, BuildConfig::getApplicationId, applicationId)
                .eq(environmentId != null, BuildConfig::getEnvironmentId, environmentId)
                .eq(status != null, BuildConfig::getStatus, status)
                .orderByAsc(BuildConfig::getConfigCode));
        return new PageResponse<>(result.getRecords().stream().map(this::toResponse).toList(),
                result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 查询单个构建配置详情。 */
    public BuildConfigResponse get(Long id) {
        return toResponse(getRequiredConfig(id));
    }

    /** 查询应用唯一的构建配置；仅兼容旧聚合保存流程，存在多份时不再返回任意记录。 */
    public BuildConfigResponse getByApplicationId(Long applicationId) {
        List<BuildConfig> configs = buildConfigMapper.selectList(Wrappers.<BuildConfig>lambdaQuery()
                .eq(BuildConfig::getApplicationId, applicationId));
        return configs.size() == 1 ? toResponse(configs.getFirst()) : null;
    }

    /** 创建应用唯一的构建配置和全部受控步骤。 */
    @Transactional(rollbackFor = Exception.class)
    public BuildConfigResponse create(BuildConfigRequest request) {
        validateRequest(request, null);
        ensureConfigCodeAvailable(request.configCode().trim(), null);
        ensureApplicationEnvironmentConfigAvailable(request.applicationId(), request.environmentId(), null);
        BuildConfig config = new BuildConfig();
        applyRequest(config, request, true);
        buildConfigMapper.insert(config);
        replaceSteps(config.getId(), request.steps());
        LOGGER.info("新增构建配置 buildConfigId={} configCode={} applicationId={}",
                config.getId(), config.getConfigCode(), config.getApplicationId());
        return toResponse(config);
    }

    /** 修改构建配置；构建配置编码创建后不可更改。 */
    @Transactional(rollbackFor = Exception.class)
    public BuildConfigResponse update(Long id, BuildConfigRequest request) {
        BuildConfig config = getRequiredConfig(id);
        if (!config.getConfigCode().equals(request.configCode().trim())) {
            throw new IllegalArgumentException("构建配置编码创建后不允许修改");
        }
        validateRequest(request, id);
        ensureApplicationEnvironmentConfigAvailable(request.applicationId(), request.environmentId(), id);
        applyRequest(config, request, false);
        buildConfigMapper.updateById(config);
        List<BuildConfigStep> oldSteps = buildConfigStepMapper.selectList(Wrappers.<BuildConfigStep>lambdaQuery()
                .eq(BuildConfigStep::getBuildConfigId, id));
        for (BuildConfigStep oldStep : oldSteps) {
            buildConfigStepMapper.deleteById(oldStep.getId());
        }
        replaceSteps(id, request.steps());
        LOGGER.info("修改构建配置 buildConfigId={} configCode={} applicationId={}",
                config.getId(), config.getConfigCode(), config.getApplicationId());
        return toResponse(config);
    }

    /** 启用或停用构建配置。 */
    @Transactional(rollbackFor = Exception.class)
    public BuildConfigResponse updateStatus(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new IllegalArgumentException("构建配置状态只能为0或1");
        }
        BuildConfig config = getRequiredConfig(id);
        config.setStatus(status);
        buildConfigMapper.updateById(config);
        LOGGER.info("更新构建配置状态 buildConfigId={} status={}", id, status);
        return toResponse(config);
    }

    /** 删除构建配置和未被任务引用的步骤；任务引用校验在构建任务模块接入后补充。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        BuildConfig config = getRequiredConfig(id);
        Long taskCount = buildTaskMapper.selectCount(Wrappers.<BuildTask>lambdaQuery()
                .eq(BuildTask::getBuildConfigId, id));
        if (taskCount != null && taskCount > 0) {
            throw new IllegalStateException("构建配置已产生打包记录，不能删除");
        }
        List<BuildConfigStep> steps = buildConfigStepMapper.selectList(Wrappers.<BuildConfigStep>lambdaQuery()
                .eq(BuildConfigStep::getBuildConfigId, id));
        for (BuildConfigStep step : steps) {
            buildConfigStepMapper.deleteById(step.getId());
        }
        buildConfigMapper.deleteById(id);
        LOGGER.info("删除构建配置 buildConfigId={} configCode={}", config.getId(), config.getConfigCode());
    }

    /**
     * 保存前静态校验构建配置草稿，不读写 Git 仓库。
     * 指定构建 JDK 时会执行一次 java -version 版本探测，用于提前暴露路径或版本问题。
     */
    public BuildConfigResponse preview(BuildConfigRequest request) {
        validateRequest(request, null);
        BuildConfig config = new BuildConfig();
        applyRequest(config, request, true);
        return new BuildConfigResponse(null, config.getConfigCode(), config.getConfigName(), config.getApplicationId(),
                config.getEnvironmentId(), config.getRepositoryUrl(), config.getGitCredentialId(), config.getDefaultBranch(), config.getBuildTool(), config.getJdkHome(), config.getArtifactSourcePath(), config.getArtifactPackagingMode(),
                config.getArtifactNameRule(), config.getTimeoutSeconds(), config.getStatus(), config.getRemark(),
                request.steps().stream().sorted(Comparator.comparing(BuildConfigStepRequest::stepOrder))
                        .map(step -> new BuildConfigStepResponse(null, step.stepOrder(), step.stepName().trim(),
                                step.operationType().trim(), List.copyOf(step.arguments()), normalizeOptionalText(step.workingDirectory()),
                                step.timeoutSeconds(), normalizeOptionalText(step.remark())))
                        .toList());
    }

    private void validateRequest(BuildConfigRequest request, Long excludedId) {
        Application application = applicationService.getRequiredApplication(request.applicationId());
        if (request.environmentId() != null) {
            environmentService.getRequiredEnvironment(request.environmentId());
        }
        validateGitSource(request);
        validateArtifactRule(application.getApplicationType(), request);
        validateArtifactNameRule(application.getApplicationType(), request.artifactNameRule().trim());
        validateSteps(request.buildTool().trim(), request.steps());
    }

    /** 校验当前构建配置的仓库地址格式与凭证可用性，避免不同环境配置相互依赖。 */
    private void validateGitSource(BuildConfigRequest request) {
        String repositoryUrl = request.repositoryUrl().trim();
        if (!HTTP_REPOSITORY_PATTERN.matcher(repositoryUrl).matches()
                && !SSH_REPOSITORY_PATTERN.matcher(repositoryUrl).matches()) {
            throw new IllegalArgumentException("Git仓库地址仅支持HTTP(S)或SSH地址");
        }
        if (request.gitCredentialId() == null) {
            return;
        }
        // 仅校验凭证存在且启用，连接通道由仓库地址协议决定，不再限制凭证类型与协议的组合。
        gitCredentialService.getRequiredEnabledCredential(request.gitCredentialId());
    }

    private void validateArtifactRule(String applicationType, BuildConfigRequest request) {
        String sourcePath = request.artifactSourcePath().trim();
        if (!SAFE_RELATIVE_PATH.matcher(sourcePath).matches() || sourcePath.contains("**")) {
            throw new IllegalArgumentException("构建产物路径必须是安全的相对路径，且仅允许文件名段使用单个通配符");
        }
        boolean directoryPackaging = "DIRECTORY_TO_ZIP".equals(request.artifactPackagingMode());
        if ("ZIP".equals(applicationType)) {
            // 单文件归档只做搬运，产物必须是已存在的 .zip；目录产物必须交给平台压缩，两者不可混用。
            if (!directoryPackaging && !sourcePath.toLowerCase().endsWith(".zip")) {
                throw new IllegalArgumentException("ZIP应用选择单文件归档时，产物路径必须是.zip文件；若产物是目录，请把归档方式改为目录压缩为ZIP");
            }
        } else if (directoryPackaging) {
            throw new IllegalArgumentException("JAR和WAR应用仅支持单文件归档");
        } else if ("JAR".equals(applicationType) && !sourcePath.toLowerCase().endsWith(".jar")) {
            throw new IllegalArgumentException("JAR应用产物路径必须以.jar结尾");
        } else if ("WAR".equals(applicationType) && !sourcePath.toLowerCase().endsWith(".war")) {
            throw new IllegalArgumentException("WAR应用产物路径必须以.war结尾");
        }
    }

    private void validateArtifactNameRule(String applicationType, String artifactNameRule) {
        if (!SAFE_ARTIFACT_NAME.matcher(artifactNameRule).matches()) {
            throw new IllegalArgumentException("制品名称规则包含非法字符");
        }
        String remaining = artifactNameRule;
        for (String placeholder : ALLOWED_PLACEHOLDERS) {
            remaining = remaining.replace(placeholder, "");
        }
        if (remaining.contains("${") || remaining.contains("}")) {
            throw new IllegalArgumentException("制品名称规则包含不支持的占位符");
        }
        // JAR/WAR 发布时按包文件名直接覆盖目标机上的制品,启动脚本引用的是固定文件名;
        // 一旦使用随构建变化的占位符,每次发布落盘的文件名都不同,重启后仍是旧包
        if ("JAR".equals(applicationType) || "WAR".equals(applicationType)) {
            for (String placeholder : VARYING_PLACEHOLDERS) {
                if (artifactNameRule.contains(placeholder)) {
                    throw new IllegalArgumentException(
                            "JAR/WAR 应用的包文件名必须固定，不能使用会随构建变化的占位符：" + placeholder);
                }
            }
        }
    }

    private void validateSteps(String buildTool, List<BuildConfigStepRequest> steps) {
        Set<Integer> orders = new HashSet<>();
        for (BuildConfigStepRequest step : steps) {
            if (!orders.add(step.stepOrder())) {
                throw new IllegalArgumentException("构建步骤顺序不能重复");
            }
            if (!isOperationAllowed(buildTool, step.operationType().trim())) {
                throw new IllegalArgumentException("构建工具与步骤操作不匹配");
            }
            if (step.stepOrder() > steps.size()) {
                throw new IllegalArgumentException("构建步骤顺序必须连续且从1开始");
            }
            validateRelativeDirectory(step.workingDirectory());
            for (String argument : step.arguments()) {
                if (argument == null || !SAFE_ARGUMENT.matcher(argument).matches()) {
                    throw new IllegalArgumentException("构建步骤参数包含非法字符");
                }
            }
            if (("NPM_RUN".equals(step.operationType()) || "PNPM_RUN".equals(step.operationType()))
                    && (step.arguments().isEmpty() || !SAFE_SCRIPT_NAME.matcher(step.arguments().getFirst()).matches())) {
                throw new IllegalArgumentException("npm或pnpm运行步骤必须以合法脚本名作为第一个参数");
            }
        }
        for (int order = 1; order <= steps.size(); order++) {
            if (!orders.contains(order)) {
                throw new IllegalArgumentException("构建步骤顺序必须连续且从1开始");
            }
        }
    }

    private boolean isOperationAllowed(String buildTool, String operationType) {
        return ("MAVEN".equals(buildTool) && "MAVEN_EXECUTE".equals(operationType))
                || ("NPM".equals(buildTool) && ("NPM_INSTALL".equals(operationType) || "NPM_RUN".equals(operationType)))
                || ("PNPM".equals(buildTool) && ("PNPM_INSTALL".equals(operationType) || "PNPM_RUN".equals(operationType)));
    }

    private void validateRelativeDirectory(String directory) {
        if (directory != null && !directory.isBlank()
                && (!SAFE_RELATIVE_PATH.matcher(directory.trim()).matches() || directory.contains("*"))) {
            throw new IllegalArgumentException("构建步骤目录必须是安全的相对路径且不允许通配符");
        }
    }

    private void applyRequest(BuildConfig config, BuildConfigRequest request, boolean creating) {
        if (creating) {
            config.setConfigCode(request.configCode().trim());
        }
        config.setConfigName(request.configName().trim());
        config.setApplicationId(request.applicationId());
        config.setEnvironmentId(request.environmentId());
        config.setRepositoryUrl(request.repositoryUrl().trim());
        config.setGitCredentialId(request.gitCredentialId());
        config.setDefaultBranch(request.defaultBranch().trim());
        config.setBuildTool(request.buildTool().trim());
        config.setJdkHome(resolveJdkHome(request.jdkHome()));
        config.setArtifactSourcePath(request.artifactSourcePath().trim());
        config.setArtifactPackagingMode(request.artifactPackagingMode().trim());
        config.setArtifactNameRule(request.artifactNameRule().trim());
        config.setTimeoutSeconds(request.timeoutSeconds());
        config.setStatus(request.status());
        config.setRemark(normalizeOptionalText(request.remark()));
    }

    /**
     * 校验并规范化构建配置指定的 JDK 路径。
     * 留空表示继承全局构建 JDK；填写时必须是可执行的本机 JDK 安装目录，避免打包时才暴露路径错误。
     */
    private String resolveJdkHome(String jdkHome) {
        if (jdkHome == null || jdkHome.isBlank()) return null;
        return globalConfigService.verifyJavaHome(jdkHome).home().toString();
    }

    private void replaceSteps(Long buildConfigId, List<BuildConfigStepRequest> requests) {
        for (BuildConfigStepRequest request : requests) {
            BuildConfigStep step = new BuildConfigStep();
            step.setBuildConfigId(buildConfigId);
            step.setStepOrder(request.stepOrder());
            step.setStepName(request.stepName().trim());
            step.setOperationType(request.operationType().trim());
            step.setArgumentsJson(writeArguments(request.arguments()));
            step.setWorkingDirectory(normalizeOptionalText(request.workingDirectory()));
            step.setTimeoutSeconds(request.timeoutSeconds());
            step.setRemark(normalizeOptionalText(request.remark()));
            buildConfigStepMapper.insert(step);
        }
    }

    private BuildConfig getRequiredConfig(Long id) {
        BuildConfig config = buildConfigMapper.selectById(id);
        if (config == null) {
            throw new IllegalArgumentException("构建配置不存在或已删除");
        }
        return config;
    }

    private void ensureConfigCodeAvailable(String configCode, Long excludedId) {
        Long count = buildConfigMapper.selectCount(Wrappers.<BuildConfig>lambdaQuery()
                .eq(BuildConfig::getConfigCode, configCode)
                .ne(excludedId != null, BuildConfig::getId, excludedId));
        if (count != null && count > 0) {
            throw new IllegalArgumentException("构建配置编码已存在");
        }
    }

    /** 同一应用的同一环境只能维护一份构建配置。 */
    private void ensureApplicationEnvironmentConfigAvailable(Long applicationId, Long environmentId, Long excludedId) {
        Long count = buildConfigMapper.selectCount(Wrappers.<BuildConfig>lambdaQuery()
                .eq(BuildConfig::getApplicationId, applicationId)
                .eq(BuildConfig::getEnvironmentId, environmentId)
                .ne(excludedId != null, BuildConfig::getId, excludedId));
        if (count != null && count > 0) {
            throw new IllegalArgumentException("当前应用在所选环境已配置打包规则，请直接编辑已有配置");
        }
    }

    private BuildConfigResponse toResponse(BuildConfig config) {
        List<BuildConfigStepResponse> steps = buildConfigStepMapper.selectList(Wrappers.<BuildConfigStep>lambdaQuery()
                        .eq(BuildConfigStep::getBuildConfigId, config.getId())
                        .orderByAsc(BuildConfigStep::getStepOrder))
                .stream().map(this::toStepResponse).toList();
        return new BuildConfigResponse(config.getId(), config.getConfigCode(), config.getConfigName(), config.getApplicationId(),
                config.getEnvironmentId(), config.getRepositoryUrl(), config.getGitCredentialId(), config.getDefaultBranch(), config.getBuildTool(), config.getJdkHome(), config.getArtifactSourcePath(), config.getArtifactPackagingMode(),
                config.getArtifactNameRule(), config.getTimeoutSeconds(), config.getStatus(), config.getRemark(), steps);
    }

    private BuildConfigStepResponse toStepResponse(BuildConfigStep step) {
        return new BuildConfigStepResponse(step.getId(), step.getStepOrder(), step.getStepName(), step.getOperationType(),
                readArguments(step.getArgumentsJson()), step.getWorkingDirectory(), step.getTimeoutSeconds(), step.getRemark());
    }

    private String writeArguments(List<String> arguments) {
        try {
            return objectMapper.writeValueAsString(arguments);
        } catch (Exception exception) {
            throw new IllegalStateException("构建步骤参数序列化失败", exception);
        }
    }

    private List<String> readArguments(String argumentsJson) {
        try {
            return objectMapper.readValue(argumentsJson, new TypeReference<List<String>>() { });
        } catch (Exception exception) {
            throw new IllegalStateException("构建步骤参数读取失败", exception);
        }
    }

    private String normalizeOptionalText(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
