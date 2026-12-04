package com.laosuye.verflow.modules.database.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.crypto.SecretCryptoService;
import com.laosuye.verflow.modules.database.dto.DatabaseConfigRequest;
import com.laosuye.verflow.modules.database.dto.DatabaseConfigResponse;
import com.laosuye.verflow.modules.database.dto.DatabaseTypeOption;
import com.laosuye.verflow.modules.database.entity.DatabaseConfig;
import com.laosuye.verflow.modules.database.entity.DbScript;
import com.laosuye.verflow.modules.database.enums.DatabaseType;
import com.laosuye.verflow.modules.database.mapper.DatabaseConfigMapper;
import com.laosuye.verflow.modules.database.mapper.DbScriptMapper;
import com.laosuye.verflow.modules.deployment.entity.DeploymentConfig;
import com.laosuye.verflow.modules.deployment.mapper.DeploymentConfigMapper;
import jakarta.annotation.Resource;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 数据库配置管理服务，负责连接信息维护、JDBC 串自动拼接、密码加密与连通性测试。
 *
 * @author laosuye
 */
@Service
public class DatabaseConfigService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DatabaseConfigService.class);

    /** JDBC 登录超时秒数。 */
    private static final int LOGIN_TIMEOUT_SECONDS = 10;

    /** 数据库配置数据访问对象。 */
    @Resource
    private DatabaseConfigMapper databaseConfigMapper;
    /** 数据库脚本数据访问对象，删除配置时校验引用。 */
    @Resource
    private DbScriptMapper dbScriptMapper;
    /** 发布配置数据访问对象，删除配置时校验引用。 */
    @Resource
    private DeploymentConfigMapper deploymentConfigMapper;
    /** 敏感信息加解密服务。 */
    @Autowired
    private SecretCryptoService cryptoService;

    /** 分页查询数据库配置。 */
    public PageResponse<DatabaseConfigResponse> page(String keyword, long pageNo, long pageSize) {
        Page<DatabaseConfig> page = new Page<>(pageNo, pageSize);
        String normalizedKeyword = normalizeOptionalText(keyword);
        IPage<DatabaseConfig> result = databaseConfigMapper.selectPage(page, Wrappers.<DatabaseConfig>lambdaQuery()
                .and(normalizedKeyword != null, wrapper -> wrapper
                        .like(DatabaseConfig::getConfigName, normalizedKeyword)
                        .or()
                        .like(DatabaseConfig::getDatabaseName, normalizedKeyword)
                        .or()
                        .like(DatabaseConfig::getHost, normalizedKeyword))
                .orderByAsc(DatabaseConfig::getConfigName));
        return new PageResponse<>(result.getRecords().stream().map(this::toResponse).toList(),
                result.getTotal(), result.getCurrent(), result.getSize());
    }

    /** 查询所有启用的数据库配置，供下拉选择使用。 */
    public List<DatabaseConfigResponse> listEnabled() {
        return databaseConfigMapper.selectList(Wrappers.<DatabaseConfig>lambdaQuery()
                        .eq(DatabaseConfig::getStatus, 1)
                        .orderByAsc(DatabaseConfig::getConfigName))
                .stream().map(this::toResponse).toList();
    }

    /** 返回支持的数据库类型选项，前端据此渲染下拉并自动带出默认端口与驱动。 */
    public List<DatabaseTypeOption> listDatabaseTypes() {
        return Arrays.stream(DatabaseType.values())
                .map(type -> new DatabaseTypeOption(type.name(), type.getLabel(),
                        type.getDefaultPort(), type.getDriverClass()))
                .toList();
    }

    /** 新增数据库配置。 */
    @Transactional(rollbackFor = Exception.class)
    public DatabaseConfigResponse create(DatabaseConfigRequest request) {
        if (!request.hasPassword()) {
            throw new IllegalArgumentException("数据库密码不能为空");
        }
        String configName = request.configName().trim();
        ensureConfigNameAvailable(configName, null);
        DatabaseType type = resolveType(request.databaseType());
        DatabaseConfig config = new DatabaseConfig();
        applyRequest(config, request, configName, type, true);
        databaseConfigMapper.insert(config);
        LOGGER.info("新增数据库配置 databaseConfigId={} configName={} type={}",
                config.getId(), config.getConfigName(), config.getDatabaseType());
        return toResponse(config);
    }

    /** 修改数据库配置；密码留空表示保持原密码不变。 */
    @Transactional(rollbackFor = Exception.class)
    public DatabaseConfigResponse update(Long id, DatabaseConfigRequest request) {
        DatabaseConfig config = getRequired(id);
        String configName = request.configName().trim();
        ensureConfigNameAvailable(configName, id);
        DatabaseType type = resolveType(request.databaseType());
        applyRequest(config, request, configName, type, false);
        databaseConfigMapper.updateById(config);
        LOGGER.info("修改数据库配置 databaseConfigId={} configName={} type={}",
                config.getId(), config.getConfigName(), config.getDatabaseType());
        return toResponse(config);
    }

    /** 逻辑删除数据库配置；仍被脚本或发布配置引用时拒绝删除。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        DatabaseConfig config = getRequired(id);
        Long count = dbScriptMapper.selectCount(Wrappers.<DbScript>lambdaQuery()
                .eq(DbScript::getDatabaseConfigId, id));
        if (count != null && count > 0) {
            throw new IllegalArgumentException("该数据库仍被数据库脚本引用，不允许删除");
        }
        Long configCount = deploymentConfigMapper.selectCount(Wrappers.<DeploymentConfig>lambdaQuery()
                .eq(DeploymentConfig::getDatabaseConfigId, id));
        if (configCount != null && configCount > 0) {
            throw new IllegalArgumentException("该数据库仍被发布配置引用，不允许删除");
        }
        databaseConfigMapper.deleteById(id);
        LOGGER.info("删除数据库配置 databaseConfigId={} configName={}", config.getId(), config.getConfigName());
    }

    /** 测试已保存配置的数据库连接。 */
    public String testConnection(Long id) {
        DatabaseConfig config = getRequired(id);
        return testConnection(config.getJdbcUrl(), config.getDriverClass(), config.getUsername(),
                decryptPassword(config));
    }

    /**
     * 按表单参数直接测试连通性，配置无需先保存。
     * 密码为空时按编辑态处理，沿用原配置已保存的密码。
     */
    public String testConnection(DatabaseConfigRequest request) {
        DatabaseType type = resolveType(request.databaseType());
        String jdbcUrl = type.buildJdbcUrl(request.host().trim(), request.port(), request.databaseName().trim());
        String password = request.password();
        if (password == null || password.isBlank()) {
            Long configId = null;
            // 编辑态：通过配置名定位已保存密码（仅测试用途，不回显）。
            DatabaseConfig existing = databaseConfigMapper.selectOne(Wrappers.<DatabaseConfig>lambdaQuery()
                    .eq(DatabaseConfig::getConfigName, request.configName().trim())
                    .last("LIMIT 1"));
            if (existing == null) {
                throw new IllegalArgumentException("密码不能为空");
            }
            configId = existing.getId();
            password = decryptPassword(getRequired(configId));
        }
        return testConnection(jdbcUrl, type.getDriverClass(), request.username().trim(), password);
    }

    /** 建立一次轻量连接并立即关闭。 */
    private String testConnection(String jdbcUrl, String driverClass, String username, String password) {
        try {
            Class.forName(driverClass == null ? DatabaseType.MYSQL.getDriverClass() : driverClass);
            DriverManager.setLoginTimeout(LOGIN_TIMEOUT_SECONDS);
            try (Connection ignored = DriverManager.getConnection(jdbcUrl, username, password)) {
                return "数据库连接成功";
            }
        } catch (ClassNotFoundException exception) {
            throw new IllegalStateException("JDBC 驱动类不可用：" + driverClass
                    + "，请确认服务端已引入对应数据库驱动", exception);
        } catch (SQLException exception) {
            throw new IllegalStateException("数据库连接失败：" + sanitizeMessage(exception.getMessage()), exception);
        }
    }

    /**
     * 判断是否为生产库，用于手动执行二次确认。
     * 去掉环境关联后，按配置名与库名中的“生产 / prod”字样识别。
     */
    public boolean isProduction(DatabaseConfig config) {
        if (config == null) return false;
        String text = ((config.getConfigName() == null ? "" : config.getConfigName()) + " "
                + (config.getDatabaseName() == null ? "" : config.getDatabaseName())
                + " " + (config.getHost() == null ? "" : config.getHost())).toLowerCase(java.util.Locale.ROOT);
        return text.contains("生产") || text.contains("prod");
    }

    /** 按主键批量查询数据库配置，供列表补齐配置名称。 */
    public Map<Long, DatabaseConfig> getConfigMap(java.util.Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        return databaseConfigMapper.selectBatchIds(ids).stream()
                .collect(java.util.stream.Collectors.toMap(DatabaseConfig::getId, Function.identity(), (a, b) -> a));
    }

    /** 获取存在且未删除的数据库配置。 */
    public DatabaseConfig getRequired(Long id) {
        DatabaseConfig config = databaseConfigMapper.selectById(id);
        if (config == null) {
            throw new IllegalArgumentException("数据库配置不存在或已删除");
        }
        return config;
    }

    /** 解密数据库密码，仅供连接测试和脚本执行使用。 */
    public String decryptPassword(DatabaseConfig config) {
        return cryptoService.decrypt(config.getPasswordCipher());
    }

    /** 将请求字段写入实体，JDBC 串与驱动由类型统一生成。 */
    private void applyRequest(DatabaseConfig config, DatabaseConfigRequest request, String configName,
            DatabaseType type, boolean creating) {
        config.setConfigName(configName);
        config.setDatabaseType(type.name());
        config.setHost(request.host().trim());
        config.setPort(request.port() == null || request.port() <= 0 ? type.getDefaultPort() : request.port());
        config.setJdbcUrl(type.buildJdbcUrl(config.getHost(), config.getPort(), request.databaseName().trim()));
        config.setDriverClass(type.getDriverClass());
        config.setDatabaseName(request.databaseName().trim());
        config.setUsername(request.username().trim());
        if (creating || request.hasPassword()) {
            config.setPasswordCipher(cryptoService.encrypt(request.password()));
        }
        config.setStatus(request.status());
        config.setDescription(normalizeOptionalText(request.description()));
    }

    /** 解析数据库类型，未知值给出明确提示。 */
    private DatabaseType resolveType(String value) {
        DatabaseType type = DatabaseType.fromValue(value);
        if (type == null) {
            throw new IllegalArgumentException("不支持的数据库类型：" + value);
        }
        return type;
    }

    /** 校验配置名唯一。 */
    private void ensureConfigNameAvailable(String configName, Long excludedId) {
        Long count = databaseConfigMapper.selectCount(Wrappers.<DatabaseConfig>lambdaQuery()
                .eq(DatabaseConfig::getConfigName, configName)
                .ne(excludedId != null, DatabaseConfig::getId, excludedId));
        if (count != null && count > 0) {
            throw new IllegalArgumentException("数据库配置名称已存在");
        }
    }

    /** 转换为接口返回数据，不返回任何密码字段。 */
    private DatabaseConfigResponse toResponse(DatabaseConfig config) {
        DatabaseType type = DatabaseType.fromValue(config.getDatabaseType());
        return new DatabaseConfigResponse(
                config.getId(), config.getConfigName(), config.getDatabaseType(),
                type == null ? config.getDatabaseType() : type.getLabel(),
                config.getHost(), config.getPort(), config.getJdbcUrl(),
                config.getDatabaseName(), config.getUsername(), config.getDriverClass(),
                config.getStatus(), config.getDescription(), config.getCreateTime());
    }

    /** 规范可为空的文本字段。 */
    private String normalizeOptionalText(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** 避免数据库异常原文携带连接信息进入日志。 */
    private String sanitizeMessage(String message) {
        if (message == null || message.isBlank()) return "未知错误";
        return message.replaceAll("[\\r\\n]+", " ").substring(0, Math.min(message.length(), 300));
    }
}
