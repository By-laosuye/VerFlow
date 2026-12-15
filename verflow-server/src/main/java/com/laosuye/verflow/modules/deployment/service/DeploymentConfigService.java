package com.laosuye.verflow.modules.deployment.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.modules.application.entity.Application;
import com.laosuye.verflow.modules.application.service.ApplicationService;
import com.laosuye.verflow.modules.database.entity.DatabaseConfig;
import com.laosuye.verflow.modules.database.service.DatabaseConfigService;
import com.laosuye.verflow.modules.deployment.dto.DeploymentConfigRequest;
import com.laosuye.verflow.modules.deployment.dto.DeploymentConfigResponse;
import com.laosuye.verflow.modules.deployment.dto.DeploymentConfigHostResponse;
import com.laosuye.verflow.modules.deployment.dto.DeploymentConfigVariableRequest;
import com.laosuye.verflow.modules.deployment.dto.DeploymentConfigVariableResponse;
import com.laosuye.verflow.modules.deployment.dto.DeploymentScriptConfig;
import com.laosuye.verflow.modules.deployment.dto.DeploymentScriptPreviewRequest;
import com.laosuye.verflow.modules.deployment.dto.DeploymentScriptPreviewResponse;
import com.laosuye.verflow.modules.deployment.entity.DeploymentConfig;
import com.laosuye.verflow.modules.deployment.entity.DeploymentConfigHost;
import com.laosuye.verflow.modules.deployment.entity.DeploymentConfigVariable;
import com.laosuye.verflow.modules.deployment.mapper.DeploymentConfigMapper;
import com.laosuye.verflow.modules.deployment.mapper.DeploymentConfigHostMapper;
import com.laosuye.verflow.modules.deployment.mapper.DeploymentConfigVariableMapper;
import com.laosuye.verflow.modules.environment.entity.Environment;
import com.laosuye.verflow.modules.environment.service.EnvironmentService;
import com.laosuye.verflow.modules.host.entity.Host;
import com.laosuye.verflow.modules.host.entity.HostGroup;
import com.laosuye.verflow.modules.host.mapper.HostMapper;
import com.laosuye.verflow.modules.host.service.HostGroupService;
import com.laosuye.verflow.modules.release.service.ReleaseDeployPlan;
import jakarta.annotation.Resource;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 发布配置管理服务，负责应用类型对应参数的白名单校验与持久化，不执行远程发布。
 * 平台生成脚本模式下，保存时按固定模板渲染唯一的 start.sh（内含先停后启）并随配置留存。
 *
 * @author laosuye
 */
@Service
public class DeploymentConfigService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DeploymentConfigService.class);
    private static final Pattern SAFE_REMOTE_ABSOLUTE_PATH = Pattern.compile("^/(?!.*(?:\\.\\.|[\\r\\n\\u0000;&|`$]))[A-Za-z0-9._/-]{0,510}$");
    private static final Pattern SAFE_RELATIVE_PATH = Pattern.compile("^(?![\\\\/])(?!.*(?:\\.\\.|[\\r\\n\\u0000;&|`$]))[A-Za-z0-9._/-]{1,511}$");
    private static final Pattern SAFE_SCRIPT_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$");
    private static final Pattern SAFE_URL_PATH = Pattern.compile("^/(?!.*(?:[\\r\\n\\u0000;&|`$]))[A-Za-z0-9._~/%=?&-]{0,511}$");
    private static final Pattern STATUS_CODES = Pattern.compile("^[1-5][0-9]{2}(,[1-5][0-9]{2}){0,9}$");
    /** 部署制品名：固定落盘文件名，扩展名由调用方按应用类型校验。 */
    private static final Pattern SAFE_ARTIFACT_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,120}\\.(jar|war)$");
    /** JVM 参数允许的字符集合，排除引号、反引号、命令分隔与重定向符号。 */
    private static final Pattern SAFE_JVM_OPTIONS = Pattern.compile("^[A-Za-z0-9 _.,:=+\\-/@%]*$");
    /** JVM 参数中出现密码类 -D 键时整体拒绝，避免敏感信息落到目标主机明文文件。 */
    private static final Pattern SENSITIVE_JVM_OPTION = Pattern.compile("(?i)-D[^\\s]*(password|passwd|pwd|secret|token|key)=");
    private static final Set<String> SERVER_HEALTH_KEYS = Set.of("healthProtocol", "healthPort", "healthPath", "healthMethod", "expectedStatusCodes", "healthTimeoutSeconds", "retryIntervalSeconds", "retryCount");
    private static final Set<String> ZIP_KEYS = Set.of("deployRoot", "resourceDirectory", "uploadTempDirectory");
    private static final Set<String> SERVER_KEYS = Set.of("serviceRoot", "uploadDirectory", "deployDirectory", "scriptDirectory", "startScript", "logPath", "deployArtifactName");
    /** WAR 应用类型常量：容器形态下日志通常不在服务根目录，需放宽日志路径为绝对路径。 */
    private static final String APPLICATION_TYPE_WAR = "WAR";

    @Resource
    private DeploymentConfigMapper deploymentConfigMapper;
    @Resource
    private DeploymentConfigVariableMapper deploymentConfigVariableMapper;
    @Resource
    private DeploymentConfigHostMapper deploymentConfigHostMapper;
    @Resource
    private HostMapper hostMapper;
    @Resource
    private ObjectMapper objectMapper;
    @Autowired
    private ApplicationService applicationService;
    @Autowired
    private EnvironmentService environmentService;
    @Autowired
    private HostGroupService hostGroupService;
    @Autowired
    private DatabaseConfigService databaseConfigService;
    @Autowired
    private ReleaseScriptRenderer releaseScriptRenderer;

    /** 按应用、环境、状态分页查询发布配置。 */
    public PageResponse<DeploymentConfigResponse> page(Long applicationId, Long environmentId, Integer status, long pageNo, long pageSize) {
        Page<DeploymentConfig> page = new Page<>(pageNo, pageSize);
        IPage<DeploymentConfig> result = deploymentConfigMapper.selectPage(page, Wrappers.<DeploymentConfig>lambdaQuery()
                .eq(applicationId != null, DeploymentConfig::getApplicationId, applicationId)
                .eq(environmentId != null, DeploymentConfig::getEnvironmentId, environmentId)
                .eq(status != null, DeploymentConfig::getStatus, status)
                .orderByAsc(DeploymentConfig::getConfigName));
        return new PageResponse<>(result.getRecords().stream().map(this::toResponse).toList(), result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 查询单个发布配置详情。 */
    public DeploymentConfigResponse get(Long id) {
        return toResponse(getRequiredConfig(id));
    }

    /** 新增发布配置和受控参数。 */
    @Transactional(rollbackFor = Exception.class)
    public DeploymentConfigResponse create(DeploymentConfigRequest request) {
        validateRequest(request, null);
        DeploymentConfig config = new DeploymentConfig();
        applyRequest(config, request, true);
        deploymentConfigMapper.insert(config);
        replaceHosts(config.getId(), request.hostIds());
        replaceVariables(config.getId(), request.variables());
        LOGGER.info("新增发布配置 deploymentConfigId={} applicationId={}", config.getId(), config.getApplicationId());
        return toResponse(config);
    }

    /** 修改发布配置；编码不可变，防止后续任务快照关联出现歧义。 */
    @Transactional(rollbackFor = Exception.class)
    public DeploymentConfigResponse update(Long id, DeploymentConfigRequest request) {
        DeploymentConfig config = getRequiredConfig(id);
        validateRequest(request, id);
        applyRequest(config, request, false);
        deploymentConfigMapper.updateById(config);
        deploymentConfigHostMapper.selectList(Wrappers.<DeploymentConfigHost>lambdaQuery().eq(DeploymentConfigHost::getDeploymentConfigId, id))
                .forEach(host -> deploymentConfigHostMapper.deleteById(host.getId()));
        replaceHosts(id, request.hostIds());
        deploymentConfigVariableMapper.selectList(Wrappers.<DeploymentConfigVariable>lambdaQuery()
                        .eq(DeploymentConfigVariable::getDeploymentConfigId, id))
                .forEach(variable -> deploymentConfigVariableMapper.deleteById(variable.getId()));
        replaceVariables(id, request.variables());
        LOGGER.info("修改发布配置 deploymentConfigId={}", id);
        return toResponse(config);
    }

    /** 启用或停用发布配置。 */
    @Transactional(rollbackFor = Exception.class)
    public DeploymentConfigResponse updateStatus(Long id, Integer status) {
        if (status == null || (status != 0 && status != 1)) {
            throw new IllegalArgumentException("发布配置状态只能为0或1");
        }
        DeploymentConfig config = getRequiredConfig(id);
        deploymentConfigHostMapper.selectList(Wrappers.<DeploymentConfigHost>lambdaQuery().eq(DeploymentConfigHost::getDeploymentConfigId, id))
                .forEach(host -> deploymentConfigHostMapper.deleteById(host.getId()));
        config.setStatus(status);
        deploymentConfigMapper.updateById(config);
        LOGGER.info("更新发布配置状态 deploymentConfigId={} status={}", id, status);
        return toResponse(config);
    }

    /** 删除尚未被发布任务引用的配置；任务模块接入后将增加引用校验。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        DeploymentConfig config = getRequiredConfig(id);
        deploymentConfigVariableMapper.selectList(Wrappers.<DeploymentConfigVariable>lambdaQuery()
                        .eq(DeploymentConfigVariable::getDeploymentConfigId, id))
                .forEach(variable -> deploymentConfigVariableMapper.deleteById(variable.getId()));
        deploymentConfigMapper.deleteById(id);
        LOGGER.info("删除发布配置 deploymentConfigId={}", id);
    }

    /** 静态校验发布配置草稿，仅返回脱敏摘要，不保存、不发起 SSH 连接。 */
    public DeploymentConfigResponse preview(DeploymentConfigRequest request) {
        validateRequest(request, null);
        DeploymentConfig draft = new DeploymentConfig();
        applyRequest(draft, request, true);
        return toPreviewResponse(draft, request.variables());
    }

    /**
     * 仅渲染发布脚本，不校验主机分组与环境，也不写库。
     * 供发布配置页在填写过程中预览脚本内容，目录参数未填写时直接给出可读提示。
     */
    public DeploymentScriptPreviewResponse previewScripts(DeploymentScriptPreviewRequest request) {
        String applicationType = request.applicationType() == null ? "" : request.applicationType().trim();
        if (request.scriptConfig() == null) throw new IllegalArgumentException("脚本参数缺失，无法生成启动脚本");
        validateScriptConfig(applicationType, 1, request.scriptConfig());
        String serviceRoot = request.serviceRoot() == null ? "" : request.serviceRoot().trim();
        if (serviceRoot.isEmpty() || !SAFE_REMOTE_ABSOLUTE_PATH.matcher(serviceRoot).matches()) {
            throw new IllegalArgumentException("请先填写以 / 开头的服务根目录，再生成启动脚本");
        }
        DeploymentScriptConfig config = normalizeScriptConfig(applicationType, request.scriptConfig());
        config = withEnvironmentProfile(request.environmentId(), config);
        String deployPath = joinPath(serviceRoot, request.deployDirectory());
        // 日志路径与部署阶段共用同一套解析规则:脚本自己重定向,页面看到的路径必须与执行时完全一致
        String logPath = ReleaseDeployPlan.resolveLogPath(serviceRoot, request.logPath());
        return releaseScriptRenderer.render(applicationType, request.applicationName(), deployPath, logPath, config);
    }

    private void validateRequest(DeploymentConfigRequest request, Long excludedId) {
        Application application = applicationService.getRequiredApplication(request.applicationId());
        Environment environment = environmentService.getRequiredEnvironment(request.environmentId());
        HostGroup hostGroup = hostGroupService.getRequiredGroup(request.hostGroupId());
        if (Integer.valueOf(1).equals(request.status()) && !Integer.valueOf(1).equals(environment.getStatus())) {
            throw new IllegalArgumentException("启用发布配置必须选择启用状态的环境");
        }
        ensureSelectedHosts(hostGroup.getId(), request.hostIds());
        validateDatabaseConfig(application.getApplicationType(), request.databaseConfigId());
        if ("SERIAL".equals(request.deploymentMode()) && request.maxParallelism() != 1) {
            throw new IllegalArgumentException("串行发布的最大并行数必须为1");
        }
        validateVariables(application.getApplicationType(), request.variables() == null ? List.of() : request.variables(),
                request.scriptMode());
        validateScriptConfig(application.getApplicationType(), request.scriptMode(), request.scriptConfig());
    }

    /** 只有 JAR/WAR 才能关联数据库；关联时配置必须存在且处于启用状态。 */
    private void validateDatabaseConfig(String applicationType, Long databaseConfigId) {
        if (databaseConfigId == null) return;
        if ("ZIP".equals(applicationType)) {
            throw new IllegalArgumentException("ZIP 类型发布不支持关联数据库");
        }
        var config = databaseConfigService.getRequired(databaseConfigId);
        if (config.getStatus() == null || config.getStatus() != 1) {
            throw new IllegalArgumentException("关联的数据库配置必须处于启用状态");
        }
    }

    /**
     * 校验受控参数集合。
     * WAR 平台生成脚本模式下日志路径允许填绝对路径：容器日志（如 catalina.out）通常不在服务根目录下，
     * 只允许相对路径会导致启动阶段无法采集任何日志。
     */
    private void validateVariables(String applicationType, List<DeploymentConfigVariableRequest> variables,
            Integer scriptMode) {
        boolean allowAbsoluteLogPath = APPLICATION_TYPE_WAR.equals(applicationType) && Integer.valueOf(1).equals(scriptMode);
        Set<String> allowed = "ZIP".equals(applicationType)
                ? new HashSet<>(ZIP_KEYS)
                : new HashSet<>(SERVER_HEALTH_KEYS);
        if (!"ZIP".equals(applicationType)) allowed.addAll(SERVER_KEYS);
        Map<String, DeploymentConfigVariableRequest> variableMap = new HashMap<>();
        for (DeploymentConfigVariableRequest variable : variables) {
            String key = variable.variableKey().trim();
            if (!allowed.contains(key) || variableMap.put(key, variable) != null) {
                throw new IllegalArgumentException("发布参数键不合法或重复：" + key);
            }
            validateVariable(key, variable.valueType().trim(), variable.plainValue() == null ? "" : variable.plainValue().trim(),
                    allowAbsoluteLogPath, applicationType);
        }
        Set<String> required = "ZIP".equals(applicationType)
                ? Set.of("deployRoot", "resourceDirectory", "uploadTempDirectory")
                : Set.of("serviceRoot");
        if (!variableMap.keySet().containsAll(required)) {
            throw new IllegalArgumentException("发布配置缺少必要的目录或健康检查参数");
        }
        if (required.stream().anyMatch(key -> variableMap.get(key).plainValue() == null || variableMap.get(key).plainValue().isBlank())) {
            throw new IllegalArgumentException("发布配置存在未填写的必要目录");
        }
    }

    private void validateVariable(String key, String valueType, String value, boolean allowAbsoluteLogPath,
            String applicationType) {
        if (value == null || value.isBlank()) {
            if (!"serviceRoot".equals(key)) return;
            throw new IllegalArgumentException("发布参数不能为空：" + key);
        }
        if (value.indexOf('\u0000') >= 0 || value.contains("\r") || value.contains("\n")) {
            throw new IllegalArgumentException("发布参数值不能包含换行或空字节");
        }
        boolean valid = switch (key) {
            case "deployRoot", "serviceRoot" -> "PATH".equals(valueType) && SAFE_REMOTE_ABSOLUTE_PATH.matcher(value).matches();
            case "logPath" -> "PATH".equals(valueType) && (SAFE_RELATIVE_PATH.matcher(value).matches()
                    || (allowAbsoluteLogPath && SAFE_REMOTE_ABSOLUTE_PATH.matcher(value).matches()));
            case "resourceDirectory", "uploadTempDirectory", "uploadDirectory", "deployDirectory", "scriptDirectory" -> "PATH".equals(valueType) && SAFE_RELATIVE_PATH.matcher(value).matches();
            case "startScript" -> "NAME".equals(valueType) && SAFE_SCRIPT_NAME.matcher(value).matches();
            case "deployArtifactName" -> "NAME".equals(valueType) && SAFE_ARTIFACT_NAME.matcher(value).matches()
                    && value.toLowerCase(java.util.Locale.ROOT).endsWith("." + applicationType.toLowerCase(java.util.Locale.ROOT));
            case "healthProtocol" -> "ENUM".equals(valueType) && Set.of("HTTP", "HTTPS", "TCP").contains(value);
            case "healthPort" -> "PORT".equals(valueType) && isIntegerInRange(value, 1, 65535);
            case "healthPath" -> "URL_PATH".equals(valueType) && SAFE_URL_PATH.matcher(value).matches();
            case "healthMethod" -> "ENUM".equals(valueType) && Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS").contains(value);
            case "expectedStatusCodes" -> "STATUS_CODES".equals(valueType) && STATUS_CODES.matcher(value).matches();
            case "healthTimeoutSeconds" -> "INTEGER".equals(valueType) && isIntegerInRange(value, 1, 60);
            case "retryIntervalSeconds" -> "INTEGER".equals(valueType) && isIntegerInRange(value, 1, 300);
            case "retryCount" -> "INTEGER".equals(valueType) && isIntegerInRange(value, 0, 60);
            default -> false;
        };
        if (!valid) {
            throw new IllegalArgumentException("发布参数格式不合法：" + key);
        }
    }

    private boolean isIntegerInRange(String value, int min, int max) {
        try {
            int number = Integer.parseInt(value);
            return number >= min && number <= max;
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    /**
     * 校验平台生成脚本模式的参数。
     * ZIP 不支持脚本生成；JAR/WAR 按脚本形态校验必要字段，任何一项不合法都直接拒绝保存，
     * 避免把不可用的脚本写入目标主机后再由发布阶段暴露问题。
     */
    private void validateScriptConfig(String applicationType, Integer scriptMode, DeploymentScriptConfig config) {
        if (scriptMode == null || scriptMode == 0) return;
        if (scriptMode != 1) throw new IllegalArgumentException("脚本维护方式只能为0或1");
        if ("ZIP".equals(applicationType)) throw new IllegalArgumentException("ZIP 静态资源发布不支持生成启动脚本");
        if (config == null) throw new IllegalArgumentException("开启平台生成脚本后必须填写脚本参数");
        String flavor = releaseScriptRenderer.flavorOf(applicationType);
        if (config.flavor() != null && !config.flavor().isBlank() && !flavor.equals(config.flavor().trim())) {
            throw new IllegalArgumentException("脚本形态与应用类型不匹配：" + flavor);
        }
        validateJavaHome(config.javaHome());
        validateJvmOptions(config.jvmOpts());
        validateLogMode(config.logMode());
        if (config.stopWaitSeconds() != null && (config.stopWaitSeconds() < 1 || config.stopWaitSeconds() > 120)) {
            throw new IllegalArgumentException("停止等待秒数必须在 1 到 120 之间");
        }
        if (ReleaseScriptRenderer.FLAVOR_TOMCAT_CONTAINER.equals(flavor)) {
            if (config.catalinaHome() == null || config.catalinaHome().isBlank()
                    || !SAFE_REMOTE_ABSOLUTE_PATH.matcher(config.catalinaHome().trim()).matches()) {
                throw new IllegalArgumentException("外部容器模式必须填写以 / 开头的容器根目录");
            }
            validateRelativeScript(config.startupScript(), "容器启动脚本");
            validateRelativeScript(config.shutdownScript(), "容器停止脚本");
        }
    }

    /**
     * 校验日志方式。
     * 老配置没有这个字段，留空按「平台托管」兼容；显式填写时只接受两种枚举值，
     * 避免非法值进入脚本渲染后悄悄走错分支。
     */
    private void validateLogMode(String logMode) {
        if (logMode == null || logMode.isBlank()) return;
        String mode = logMode.trim();
        if (!DeploymentScriptConfig.LOG_MODE_PLATFORM.equals(mode)
                && !DeploymentScriptConfig.LOG_MODE_APPLICATION.equals(mode)) {
            throw new IllegalArgumentException("日志方式只能为 PLATFORM 或 APPLICATION");
        }
    }

    /**
     * 校验 JDK 根目录。
     * 只接受目录而非可执行文件：填成 /opt/jdk-21/bin/java 会与脚本内的 /bin/java 再拼接一次，
     * 得到无法执行的路径，因此在保存阶段直接阻断并给出明确提示。
     */
    private void validateJavaHome(String javaHome) {
        if (javaHome == null || javaHome.isBlank()) return;
        String trimmed = javaHome.trim();
        if (!SAFE_REMOTE_ABSOLUTE_PATH.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("JDK 目录必须是以 / 开头的绝对路径，例如 /opt/jdk-21，留空表示沿用目标主机环境");
        }
        if (trimmed.endsWith("/java")) {
            throw new IllegalArgumentException("JDK 目录请填写 JAVA_HOME 根目录，而不是 java 可执行文件路径");
        }
    }

    /** 校验 JVM 参数：只允许受控字符，且拒绝密码类 -D 参数。 */
    private void validateJvmOptions(String jvmOpts) {
        if (jvmOpts == null || jvmOpts.isBlank()) return;
        String trimmed = jvmOpts.trim();
        if (trimmed.length() > 500) throw new IllegalArgumentException("JVM 参数不能超过500个字符");
        if (!SAFE_JVM_OPTIONS.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("JVM 参数包含不允许的字符，请只使用空格、等号、冒号、逗号、点、下划线、斜杠与短横线");
        }
        if (SENSITIVE_JVM_OPTION.matcher(trimmed).find()) {
            throw new IllegalArgumentException("JVM 参数不允许包含密码、密钥或令牌类配置，敏感信息请通过环境变量注入");
        }
    }

    /** 校验容器相关相对路径，留空表示使用模板默认值。 */
    private void validateRelativeScript(String value, String label) {
        if (value == null || value.isBlank()) return;
        if (!SAFE_RELATIVE_PATH.matcher(value.trim()).matches()) {
            throw new IllegalArgumentException(label + "必须是相对容器根目录的路径");
        }
    }

    /** 将脚本参数序列化为 JSON，供页面回显与后续重新渲染。 */
    private String writeScriptConfig(DeploymentScriptConfig config) {
        try {
            return objectMapper.writeValueAsString(config);
        } catch (JsonProcessingException exception) {
            LOGGER.error("序列化脚本参数失败", exception);
            throw new IllegalArgumentException("脚本参数无法保存，请检查填写内容");
        }
    }

    /** 解析脚本参数；历史配置或数据异常时返回空，页面按手工维护模式展示。 */
    private DeploymentScriptConfig readScriptConfig(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return objectMapper.readValue(json, DeploymentScriptConfig.class);
        } catch (JsonProcessingException exception) {
            LOGGER.warn("解析脚本参数失败 message={}", exception.getMessage());
            return null;
        }
    }

    /**
     * 按配置参数渲染启动脚本。
     * 路径规则与发布执行阶段保持一致：部署目录相对服务根目录，留空表示服务根目录本身。
     * 环境的 Spring Profile 参数在这里合并，保证保存的脚本与预览结果一致。
     */
    private DeploymentScriptPreviewResponse renderScripts(String applicationType, String applicationName,
            Long environmentId, List<DeploymentConfigVariableRequest> variables, DeploymentScriptConfig config) {
        Map<String, String> values = new HashMap<>();
        if (variables != null) {
            for (DeploymentConfigVariableRequest variable : variables) {
                values.put(variable.variableKey().trim(),
                        variable.plainValue() == null ? null : variable.plainValue().trim());
            }
        }
        String serviceRoot = values.getOrDefault("serviceRoot", "");
        if (serviceRoot == null || serviceRoot.isBlank()) {
            throw new IllegalArgumentException("请先填写服务根目录，再生成启动脚本");
        }
        String deployPath = joinPath(serviceRoot, values.get("deployDirectory"));
        // 与发布执行阶段同一个解析函数,避免页面上看到的日志路径与脚本里写死的路径不一致
        String logPath = ReleaseDeployPlan.resolveLogPath(serviceRoot, values.get("logPath"));
        config = withEnvironmentProfile(environmentId, config);
        return releaseScriptRenderer.render(applicationType, applicationName, deployPath, logPath, config);
    }

    /**
     * 把环境配置的 Spring Profile 启动参数并入 JVM 参数。
     * 环境里已配置且用户启动参数里没写同名参数时才追加，避免两处真相；
     * 用户显式填写的启动参数优先，符合「环境提供默认值、应用参数可覆盖」的直觉。
     */
    private DeploymentScriptConfig withEnvironmentProfile(Long environmentId, DeploymentScriptConfig config) {
        if (environmentId == null || config == null) return config;
        String springProfile = environmentService.getRequiredEnvironment(environmentId).getSpringProfile();
        if (springProfile == null || springProfile.isBlank()) return config;
        String jvmOpts = config.jvmOpts() == null ? "" : config.jvmOpts().trim();
        if (jvmOpts.contains("spring.profiles.active")) return config;
        String merged = jvmOpts.isEmpty() ? springProfile.trim() : jvmOpts + " " + springProfile.trim();
        return new DeploymentScriptConfig(config.flavor(), config.javaHome(), merged, config.stopWaitSeconds(),
                config.catalinaHome(), config.startupScript(), config.shutdownScript(), config.logMode());
    }

    /** 拼接服务根目录与相对目录，保留与部署阶段一致的归一化结果。 */
    private String joinPath(String root, String relative) {
        if (relative == null || relative.isBlank() || ".".equals(relative.trim())) return root;
        String trimmed = relative.trim();
        while (trimmed.startsWith("./")) trimmed = trimmed.substring(2);
        return "/".equals(root) ? "/" + trimmed : root + "/" + trimmed;
    }

    private long countEnabledHosts(Long hostGroupId) {
        Long count = hostMapper.selectCount(Wrappers.<Host>lambdaQuery().eq(Host::getHostGroupId, hostGroupId).eq(Host::getStatus, 1));
        return count == null ? 0L : count;
    }

    /** 校验所有已选择主机均属于目标分组且处于启用状态。 */
    private void ensureSelectedHosts(Long hostGroupId, List<Long> hostIds) {
        if (hostIds == null || hostIds.isEmpty() || new HashSet<>(hostIds).size() != hostIds.size()) {
            throw new IllegalArgumentException("至少选择一台不重复的发布主机");
        }
        List<Host> hosts = hostMapper.selectBatchIds(hostIds);
        if (hosts.size() != hostIds.size() || hosts.stream().anyMatch(host -> !hostGroupId.equals(host.getHostGroupId()) || !Integer.valueOf(1).equals(host.getStatus()))) {
            throw new IllegalArgumentException("发布主机必须属于所选分组且处于启用状态");
        }
    }

    /**
     * 写入发布配置基础字段与脚本模式。
     * 平台生成模式下在此固化成一份启动脚本（页面编辑过就用编辑内容，否则按参数渲染），
     * 保证页面看到的脚本与实际发布写入的一致；
     * 手工维护模式下清空脚本参数与内容，避免切回手工模式后仍残留历史脚本。
     */
    private void applyRequest(DeploymentConfig config, DeploymentConfigRequest request, boolean creating) {
        config.setConfigName(request.configName().trim());
        config.setApplicationId(request.applicationId());
        config.setEnvironmentId(request.environmentId());
        config.setHostGroupId(request.hostGroupId());
        config.setDatabaseConfigId(request.databaseConfigId());
        config.setDeploymentMode(request.deploymentMode().trim());
        config.setMaxParallelism(request.maxParallelism());
        config.setBackupEnabled(request.backupEnabled() == null ? 1 : request.backupEnabled());
        config.setStatus(request.status());
        config.setRemark(normalizeOptionalText(request.remark()));
        int scriptMode = request.scriptMode() == null ? 0 : request.scriptMode();
        config.setScriptMode(scriptMode);
        if (scriptMode != 1) {
            config.setScriptConfigJson(null);
            config.setStartScriptContent(null);
            config.setStopScriptContent(null);
            return;
        }
        Application application = applicationService.getRequiredApplication(request.applicationId());
        DeploymentScriptConfig scriptConfig = normalizeScriptConfig(application.getApplicationType(), request.scriptConfig());
        config.setScriptConfigJson(writeScriptConfig(scriptConfig));
        config.setStartScriptContent(resolveScriptContent(application, request, scriptConfig));
        // 单脚本模式下不再生成 stop.sh，停止逻辑已并入 start.sh；历史列置空，避免页面回显过期内容
        config.setStopScriptContent(null);
    }

    /**
     * 取最终落库的启动脚本内容。
     * 页面手动编辑过脚本就沿用编辑内容——发布时的执行链路本来就只认快照里的这段文本，
     * 所以自定义内容无需改动部署侧任何逻辑；未编辑则按参数重新渲染，
     * 保证「只改参数、不动脚本」时参数改动依然生效。
     */
    private String resolveScriptContent(Application application, DeploymentConfigRequest request,
            DeploymentScriptConfig scriptConfig) {
        String edited = request.startScriptContent();
        if (edited != null && !edited.isBlank()) {
            String normalized = edited.replace("\r\n", "\n").replace('\r', '\n').trim();
            if (normalized.indexOf('\u0000') >= 0) {
                throw new IllegalArgumentException("启动脚本包含非法字符，请重新编辑");
            }
            LOGGER.info("发布配置使用页面编辑的启动脚本 application={} lines={}",
                    application.getApplicationName(), normalized.split("\n", -1).length);
            return normalized;
        }
        return renderScripts(application.getApplicationType(), application.getApplicationName(),
                request.environmentId(), request.variables(), scriptConfig).scriptContent();
    }

    /** 归一化脚本参数：补齐脚本形态与各默认值，保证落库与渲染使用同一份参数。 */
    private DeploymentScriptConfig normalizeScriptConfig(String applicationType, DeploymentScriptConfig config) {
        // 参数缺失时直接给业务提示，避免后续渲染空指针
        if (config == null) throw new IllegalArgumentException("请先完成启动脚本参数设置");
        String flavor = releaseScriptRenderer.flavorOf(applicationType);
        return new DeploymentScriptConfig(flavor,
                blankToNull(config.javaHome()),
                blankToNull(config.jvmOpts()),
                config.stopWaitSeconds() == null ? 20 : config.stopWaitSeconds(),
                blankToNull(config.catalinaHome()),
                blankToNull(config.startupScript()),
                blankToNull(config.shutdownScript()),
                config.logMode() == null || config.logMode().isBlank()
                        ? DeploymentScriptConfig.LOG_MODE_PLATFORM : config.logMode().trim());
    }

    /** 空白字符串统一存为空值，避免出现无意义的空串参数。 */
    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void replaceVariables(Long configId, List<DeploymentConfigVariableRequest> requests) {
        if (requests == null) return;
        for (DeploymentConfigVariableRequest request : requests) {
            DeploymentConfigVariable variable = new DeploymentConfigVariable();
            variable.setDeploymentConfigId(configId);
            variable.setVariableKey(request.variableKey().trim());
            variable.setValueType(request.valueType().trim());
            variable.setPlainValue(request.plainValue() == null ? null : request.plainValue().trim());
            variable.setSortOrder(request.sortOrder());
            variable.setRemark(normalizeOptionalText(request.remark()));
            deploymentConfigVariableMapper.insert(variable);
        }
    }

    /** 保存配置选择的目标主机，不保存 SSH 凭证或主机敏感信息。 */
    private void replaceHosts(Long configId, List<Long> hostIds) {
        for (Long hostId : hostIds) {
            DeploymentConfigHost host = new DeploymentConfigHost();
            host.setDeploymentConfigId(configId);
            host.setHostId(hostId);
            deploymentConfigHostMapper.insert(host);
        }
    }

    private DeploymentConfig getRequiredConfig(Long id) {
        DeploymentConfig config = deploymentConfigMapper.selectById(id);
        if (config == null) throw new IllegalArgumentException("发布配置不存在或已删除");
        return config;
    }

    private DeploymentConfigResponse toResponse(DeploymentConfig config) {
        List<DeploymentConfigVariableResponse> variables = deploymentConfigVariableMapper.selectList(Wrappers.<DeploymentConfigVariable>lambdaQuery()
                        .eq(DeploymentConfigVariable::getDeploymentConfigId, config.getId()).orderByAsc(DeploymentConfigVariable::getSortOrder))
                .stream().map(this::toVariableResponse).toList();
        return toResponse(config, variables, loadHostResponses(config.getId()));
    }

    private DeploymentConfigResponse toPreviewResponse(DeploymentConfig config, List<DeploymentConfigVariableRequest> requests) {
        List<DeploymentConfigVariableResponse> variables = requests.stream().map(request -> new DeploymentConfigVariableResponse(null,
                request.variableKey().trim(), request.valueType().trim(), request.plainValue() == null ? null : request.plainValue().trim(), request.sortOrder(), normalizeOptionalText(request.remark()))).toList();
        return toResponse(config, variables, List.of());
    }

    private DeploymentConfigResponse toResponse(DeploymentConfig config, List<DeploymentConfigVariableResponse> variables, List<DeploymentConfigHostResponse> hosts) {
        Application application = applicationService.getRequiredApplication(config.getApplicationId());
        Environment environment = environmentService.getRequiredEnvironment(config.getEnvironmentId());
        HostGroup hostGroup = hostGroupService.getRequiredGroup(config.getHostGroupId());
        Map<String, String> values = new HashMap<>();
        variables.forEach(variable -> values.put(variable.variableKey(), variable.plainValue()));
        String target = "ZIP".equals(application.getApplicationType()) ? values.get("deployRoot") : values.get("serviceRoot");
        DatabaseConfig databaseConfig = config.getDatabaseConfigId() == null ? null
                : databaseConfigService.getRequired(config.getDatabaseConfigId());
        return new DeploymentConfigResponse(config.getId(), config.getConfigName(), config.getApplicationId(), application.getApplicationName(),
                application.getApplicationType(), config.getEnvironmentId(), environment.getEnvironmentName(), config.getHostGroupId(),
                config.getDatabaseConfigId(), databaseConfig == null ? null : databaseConfig.getConfigName(), hostGroup.getGroupName(),
                countEnabledHosts(hostGroup.getId()), config.getDeploymentMode(), config.getMaxParallelism(),
                config.getBackupEnabled() == null ? 1 : config.getBackupEnabled(), config.getStatus(), config.getRemark(), target, hosts, variables,
                config.getScriptMode() == null ? 0 : config.getScriptMode(), readScriptConfig(config.getScriptConfigJson()),
                config.getStartScriptContent(), config.getStopScriptContent());
    }

    private List<DeploymentConfigHostResponse> loadHostResponses(Long configId) {
        List<Long> hostIds = deploymentConfigHostMapper.selectList(Wrappers.<DeploymentConfigHost>lambdaQuery().eq(DeploymentConfigHost::getDeploymentConfigId, configId))
                .stream().map(DeploymentConfigHost::getHostId).toList();
        if (hostIds.isEmpty()) return List.of();
        return hostMapper.selectBatchIds(hostIds).stream().map(host -> new DeploymentConfigHostResponse(host.getId(), host.getHostName(), host.getHostAddress(), host.getSshPort())).toList();
    }

    private DeploymentConfigVariableResponse toVariableResponse(DeploymentConfigVariable variable) {
        return new DeploymentConfigVariableResponse(variable.getId(), variable.getVariableKey(), variable.getValueType(), variable.getPlainValue(), variable.getSortOrder(), variable.getRemark());
    }

    private String normalizeOptionalText(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
