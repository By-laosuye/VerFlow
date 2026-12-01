package com.laosuye.verflow.modules.deployment.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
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
    private static final Set<String> SERVER_HEALTH_KEYS = Set.of("healthProtocol", "healthPort", "healthPath", "healthMethod", "expectedStatusCodes", "healthTimeoutSeconds", "retryIntervalSeconds", "retryCount");
    private static final Set<String> ZIP_KEYS = Set.of("deployRoot", "resourceDirectory", "uploadTempDirectory");
    private static final Set<String> SERVER_KEYS = Set.of("serviceRoot", "uploadDirectory", "deployDirectory", "scriptDirectory", "startScript", "logPath");

    @Resource
    private DeploymentConfigMapper deploymentConfigMapper;
    @Resource
    private DeploymentConfigVariableMapper deploymentConfigVariableMapper;
    @Resource
    private DeploymentConfigHostMapper deploymentConfigHostMapper;
    @Resource
    private HostMapper hostMapper;
    @Autowired
    private ApplicationService applicationService;
    @Autowired
    private EnvironmentService environmentService;
    @Autowired
    private HostGroupService hostGroupService;
    @Autowired
    private DatabaseConfigService databaseConfigService;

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
        validateVariables(application.getApplicationType(), request.variables() == null ? List.of() : request.variables());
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

    private void validateVariables(String applicationType, List<DeploymentConfigVariableRequest> variables) {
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
            validateVariable(key, variable.valueType().trim(), variable.plainValue() == null ? "" : variable.plainValue().trim());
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

    private void validateVariable(String key, String valueType, String value) {
        if (value == null || value.isBlank()) {
            if (!"serviceRoot".equals(key)) return;
            throw new IllegalArgumentException("发布参数不能为空：" + key);
        }
        if (value.indexOf('\u0000') >= 0 || value.contains("\r") || value.contains("\n")) {
            throw new IllegalArgumentException("发布参数值不能包含换行或空字节");
        }
        boolean valid = switch (key) {
            case "deployRoot", "serviceRoot" -> "PATH".equals(valueType) && SAFE_REMOTE_ABSOLUTE_PATH.matcher(value).matches();
            case "resourceDirectory", "uploadTempDirectory", "uploadDirectory", "deployDirectory", "scriptDirectory", "logPath" -> "PATH".equals(valueType) && SAFE_RELATIVE_PATH.matcher(value).matches();
            case "startScript" -> "NAME".equals(valueType) && SAFE_SCRIPT_NAME.matcher(value).matches();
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

    private void applyRequest(DeploymentConfig config, DeploymentConfigRequest request, boolean creating) {
        config.setConfigName(request.configName().trim());
        config.setApplicationId(request.applicationId());
        config.setEnvironmentId(request.environmentId());
        config.setHostGroupId(request.hostGroupId());
        config.setDatabaseConfigId(request.databaseConfigId());
        config.setDeploymentMode(request.deploymentMode().trim());
        config.setMaxParallelism(request.maxParallelism());
        config.setStatus(request.status());
        config.setRemark(normalizeOptionalText(request.remark()));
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
                countEnabledHosts(hostGroup.getId()), config.getDeploymentMode(), config.getMaxParallelism(), config.getStatus(), config.getRemark(), target, hosts, variables);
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
