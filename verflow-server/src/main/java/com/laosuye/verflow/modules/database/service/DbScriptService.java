package com.laosuye.verflow.modules.database.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.support.LogTextSanitizer;
import com.laosuye.verflow.modules.database.dto.DbScriptBatchStatusResult;
import com.laosuye.verflow.modules.database.dto.DbScriptExecutionResponse;
import com.laosuye.verflow.modules.database.dto.DbScriptLogResponse;
import com.laosuye.verflow.modules.database.dto.DbScriptRequest;
import com.laosuye.verflow.modules.database.dto.DbScriptResponse;
import com.laosuye.verflow.modules.database.entity.DatabaseConfig;
import com.laosuye.verflow.modules.database.entity.DbScript;
import com.laosuye.verflow.modules.database.entity.DbScriptExecution;
import com.laosuye.verflow.modules.database.enums.DbScriptStatus;
import com.laosuye.verflow.modules.database.mapper.DbScriptExecutionMapper;
import com.laosuye.verflow.modules.database.mapper.DbScriptMapper;
import com.laosuye.verflow.modules.system.service.SysUserService;
import jakarta.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 数据库脚本管理服务，负责脚本内容、业务日期、校验和与状态流转。
 *
 * @author laosuye
 */
@Service
public class DbScriptService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DbScriptService.class);
    /** 执行结果摘要最大长度，与数据库字段一致。 */
    private static final int MAX_REASON_LENGTH = 500;

    /** 脚本数据访问对象。 */
    @Resource
    private DbScriptMapper dbScriptMapper;
    /** 执行记录数据访问对象。 */
    @Resource
    private DbScriptExecutionMapper dbScriptExecutionMapper;
    /** 数据库配置服务，用于校验关联配置与补充名称。 */
    @Autowired
    private DatabaseConfigService databaseConfigService;
    /** 执行日志服务，用于读取执行历史日志。 */
    @Autowired
    private DbScriptExecutionService dbScriptExecutionService;
    /** 系统用户服务，用于把执行人主键解析为显示名称。 */
    @Autowired
    private SysUserService sysUserService;

    /** 列表与下载共用的排序：未执行脚本优先，组内按执行时间（更新时间）从早到晚。 */
    private static final String SCRIPT_ORDER_SQL =
            "ORDER BY CASE status WHEN '未同步' THEN 0 WHEN '执行中' THEN 1 WHEN '失败' THEN 2 WHEN '已同步' THEN 3 ELSE 4 END, update_time ASC, id ASC";

    /** 按数据库、状态和关键字分页查询脚本，未执行脚本优先。 */
    public PageResponse<DbScriptResponse> page(Long databaseConfigId, String status, String keyword,
            long pageNo, long pageSize) {
        Page<DbScript> page = new Page<>(pageNo, pageSize);
        IPage<DbScript> result = dbScriptMapper.selectPage(page, queryWrapper(databaseConfigId, status, keyword)
                .last(SCRIPT_ORDER_SQL));
        return new PageResponse<>(toResponses(result.getRecords()), result.getTotal(),
                result.getCurrent(), result.getSize());
    }

    /** 按与列表相同的筛选条件查询全部脚本，供批量下载使用。 */
    public List<DbScript> listForExport(Long databaseConfigId, String status, String keyword) {
        return dbScriptMapper.selectList(queryWrapper(databaseConfigId, status, keyword)
                .last(SCRIPT_ORDER_SQL));
    }

    /** 查询指定数据库配置下的未同步脚本，按业务日期升序，供发布阶段复用。 */
    public List<DbScript> listPending(Long databaseConfigId) {
        return dbScriptMapper.selectList(Wrappers.<DbScript>lambdaQuery()
                .eq(DbScript::getDatabaseConfigId, databaseConfigId)
                .eq(DbScript::getStatus, DbScriptStatus.PENDING.getValue())
                .orderByAsc(DbScript::getScriptDate)
                .orderByAsc(DbScript::getId));
    }

    /** 查询全部未同步脚本，按业务日期升序，供一键执行扫描。 */
    public List<DbScript> listAllPending() {
        return dbScriptMapper.selectList(Wrappers.<DbScript>lambdaQuery()
                .eq(DbScript::getStatus, DbScriptStatus.PENDING.getValue())
                .orderByAsc(DbScript::getScriptDate)
                .orderByAsc(DbScript::getId));
    }

    /** 新增脚本，初始状态固定为未同步。 */
    @Transactional(rollbackFor = Exception.class)
    public DbScriptResponse create(DbScriptRequest request) {
        requireEnabledConfig(request.databaseConfigId());
        DbScript script = new DbScript();
        applyRequest(script, request);
        script.setStatus(DbScriptStatus.PENDING.getValue());
        script.setExecutionCount(0);
        script.setLastExecutionId(null);
        dbScriptMapper.insert(script);
        LOGGER.info("新增数据库脚本 scriptId={} scriptDate={} databaseConfigId={}",
                script.getId(), script.getScriptDate(), script.getDatabaseConfigId());
        return toResponse(script);
    }

    /** 修改脚本；已同步或执行中的脚本禁止改动，避免校验失效。 */
    @Transactional(rollbackFor = Exception.class)
    public DbScriptResponse update(Long id, DbScriptRequest request) {
        DbScript script = getRequired(id);
        if (DbScriptStatus.isLocked(script.getStatus())) {
            throw new IllegalArgumentException("已同步或执行中的脚本不允许修改，请先重置状态");
        }
        requireEnabledConfig(request.databaseConfigId());
        applyRequest(script, request);
        dbScriptMapper.updateById(script);
        LOGGER.info("修改数据库脚本 scriptId={} scriptDate={}", script.getId(), script.getScriptDate());
        return toResponse(script);
    }

    /** 逻辑删除脚本；执行中的脚本禁止删除。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        DbScript script = getRequired(id);
        if (DbScriptStatus.RUNNING.getValue().equals(script.getStatus())) {
            throw new IllegalArgumentException("执行中的脚本不允许删除");
        }
        dbScriptMapper.deleteById(id);
        LOGGER.info("删除数据库脚本 scriptId={} scriptDate={}", script.getId(), script.getScriptDate());
    }

    /** 人工标记脚本为已同步，用于外部执行完成后的状态确认。 */
    @Transactional(rollbackFor = Exception.class)
    public DbScriptResponse markSynced(Long id) {
        DbScript script = getRequired(id);
        if (DbScriptStatus.RUNNING.getValue().equals(script.getStatus())) {
            throw new IllegalArgumentException("执行中的脚本不允许标记已同步");
        }
        if (DbScriptStatus.SUCCESS.getValue().equals(script.getStatus())) {
            throw new IllegalArgumentException("脚本已经是已同步状态");
        }
        script.setStatus(DbScriptStatus.SUCCESS.getValue());
        dbScriptMapper.updateById(script);
        LOGGER.info("标记数据库脚本已同步 scriptId={} scriptDate={}", script.getId(), script.getScriptDate());
        return toResponse(script);
    }

    /** 人工重置脚本为未同步，原因写入最近一次执行记录。 */
    @Transactional(rollbackFor = Exception.class)
    public DbScriptResponse reset(Long id, String reason) {
        DbScript script = getRequired(id);
        if (DbScriptStatus.RUNNING.getValue().equals(script.getStatus())) {
            throw new IllegalArgumentException("执行中的脚本不允许重置");
        }
        if (DbScriptStatus.PENDING.getValue().equals(script.getStatus())) {
            throw new IllegalArgumentException("脚本已经是未同步状态");
        }
        script.setStatus(DbScriptStatus.PENDING.getValue());
        dbScriptMapper.updateById(script);
        appendResetReason(script, reason);
        LOGGER.info("重置数据库脚本 scriptId={} scriptDate={} reason={}", script.getId(), script.getScriptDate(), reason);
        return toResponse(script);
    }

    /** 批量标记脚本为已同步，跳过执行中或已同步的脚本。 */
    @Transactional(rollbackFor = Exception.class)
    public DbScriptBatchStatusResult markSyncedBatch(List<Long> ids) {
        int success = 0;
        int skipped = 0;
        for (Long id : ids) {
            DbScript script = dbScriptMapper.selectById(id);
            if (script == null || DbScriptStatus.RUNNING.getValue().equals(script.getStatus())
                    || DbScriptStatus.SUCCESS.getValue().equals(script.getStatus())) {
                skipped++;
                continue;
            }
            script.setStatus(DbScriptStatus.SUCCESS.getValue());
            dbScriptMapper.updateById(script);
            LOGGER.info("批量标记数据库脚本已同步 scriptId={} scriptDate={}", script.getId(), script.getScriptDate());
            success++;
        }
        return new DbScriptBatchStatusResult(ids.size(), success, skipped);
    }

    /** 批量重置脚本为未同步，跳过执行中或未同步的脚本；原因写入各脚本最近一次执行记录。 */
    @Transactional(rollbackFor = Exception.class)
    public DbScriptBatchStatusResult resetBatch(List<Long> ids, String reason) {
        int success = 0;
        int skipped = 0;
        for (Long id : ids) {
            DbScript script = dbScriptMapper.selectById(id);
            if (script == null || DbScriptStatus.RUNNING.getValue().equals(script.getStatus())
                    || DbScriptStatus.PENDING.getValue().equals(script.getStatus())) {
                skipped++;
                continue;
            }
            script.setStatus(DbScriptStatus.PENDING.getValue());
            dbScriptMapper.updateById(script);
            appendResetReason(script, reason);
            LOGGER.info("批量重置数据库脚本 scriptId={} scriptDate={} reason={}",
                    script.getId(), script.getScriptDate(), reason);
            success++;
        }
        return new DbScriptBatchStatusResult(ids.size(), success, skipped);
    }

    /** 查询脚本执行历史。 */
    public List<DbScriptExecutionResponse> listExecutions(Long scriptId) {
        getRequired(scriptId);
        List<DbScriptExecution> executions = dbScriptExecutionMapper.selectList(
                Wrappers.<DbScriptExecution>lambdaQuery()
                        .eq(DbScriptExecution::getScriptId, scriptId)
                        .orderByDesc(DbScriptExecution::getCreateTime));
        Map<Long, String> operatorNames = sysUserService.resolveNames(
                executions.stream().map(DbScriptExecution::getExecutedBy).toList());
        return executions.stream()
                .map(execution -> toExecutionResponse(execution,
                        operatorNames.getOrDefault(execution.getExecutedBy(), "系统")))
                .toList();
    }

    /** 获取存在且未删除的执行记录。 */
    public DbScriptExecution getExecution(Long executionId) {
        DbScriptExecution execution = dbScriptExecutionMapper.selectById(executionId);
        if (execution == null) {
            throw new IllegalArgumentException("执行记录不存在或已删除");
        }
        return execution;
    }

    /** 读取执行日志。 */
    public DbScriptLogResponse getLog(Long executionId) {
        return dbScriptExecutionService.readLog(getExecution(executionId));
    }

    /** 获取存在且未删除的脚本。 */
    public DbScript getRequired(Long id) {
        DbScript script = dbScriptMapper.selectById(id);
        if (script == null) {
            throw new IllegalArgumentException("数据库脚本不存在或已删除");
        }
        return script;
    }

    /** 构建列表与下载共用的筛选条件。 */
    private LambdaQueryWrapper<DbScript> queryWrapper(Long databaseConfigId, String status, String keyword) {
        String normalizedKeyword = normalizeOptionalText(keyword);
        return Wrappers.<DbScript>lambdaQuery()
                .eq(databaseConfigId != null, DbScript::getDatabaseConfigId, databaseConfigId)
                .eq(status != null && !status.isBlank(), DbScript::getStatus, status)
                .and(normalizedKeyword != null, wrapper -> wrapper
                        .like(DbScript::getProvider, normalizedKeyword)
                        .or()
                        .like(DbScript::getDescription, normalizedKeyword));
    }

    /** 校验关联的数据库连接存在且启用。 */
    private void requireEnabledConfig(Long databaseConfigId) {
        DatabaseConfig config = databaseConfigService.getRequired(databaseConfigId);
        if (config.getStatus() == null || config.getStatus() != 1) {
            throw new IllegalArgumentException("关联的数据库配置已停用");
        }
    }

    /** 将请求字段写入实体并计算校验和。 */
    private void applyRequest(DbScript script, DbScriptRequest request) {
        script.setScriptDate(request.scriptDate());
        script.setProvider(normalizeOptionalText(request.provider()));
        script.setDatabaseConfigId(request.databaseConfigId());
        String sqlContent = request.sqlContent();
        script.setSqlContent(sqlContent);
        script.setChecksum(calculateChecksum(sqlContent));
        script.setDescription(normalizeOptionalText(request.description()));
    }

    /** 计算 SQL 内容 SHA-256。 */
    private String calculateChecksum(String content) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(digest.length * 2);
            for (byte item : digest) builder.append(String.format("%02x", item));
            return builder.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("SQL 内容校验和计算失败", exception);
        }
    }

    /** 把重置原因追加到最近一次执行记录的结果摘要。 */
    private void appendResetReason(DbScript script, String reason) {
        if (script.getLastExecutionId() == null) return;
        DbScriptExecution execution = dbScriptExecutionMapper.selectById(script.getLastExecutionId());
        if (execution == null) return;
        String normalizedReason = LogTextSanitizer.sanitize(reason).replaceAll("[\\r\\n]+", " ").trim();
        String suffix = "人工重置原因：" + normalizedReason;
        String combined = (execution.getResultMessage() == null ? "" : execution.getResultMessage()) + "；" + suffix;
        execution.setResultMessage(combined.substring(0, Math.min(combined.length(), MAX_REASON_LENGTH)));
        dbScriptExecutionMapper.updateById(execution);
    }

    /** 批量转换为返回数据，一次查询补齐数据库配置名称。 */
    private List<DbScriptResponse> toResponses(List<DbScript> scripts) {
        if (scripts == null || scripts.isEmpty()) return List.of();
        List<Long> configIds = scripts.stream().map(DbScript::getDatabaseConfigId).distinct().toList();
        Map<Long, DatabaseConfig> configMap = databaseConfigService.getConfigMap(configIds);
        return scripts.stream()
                .map(script -> toResponse(script, configMap))
                .toList();
    }

    /** 单条转换。 */
    private DbScriptResponse toResponse(DbScript script) {
        return toResponses(List.of(script)).get(0);
    }

    /** 按已加载的配置映射转换单条脚本。 */
    private DbScriptResponse toResponse(DbScript script, Map<Long, DatabaseConfig> configMap) {
        return new DbScriptResponse(
                script.getId(), script.getScriptDate(), script.getDatabaseConfigId(),
                configMap.containsKey(script.getDatabaseConfigId())
                        ? configMap.get(script.getDatabaseConfigId()).getConfigName() : null,
                script.getProvider(), script.getSqlContent(), script.getStatus(), script.getExecutionCount(),
                script.getLastExecutionId(), script.getDescription(), script.getCreateTime(),
                script.getUpdateTime());
    }

    /** 执行记录转换。 */
    private DbScriptExecutionResponse toExecutionResponse(DbScriptExecution execution, String operatorName) {
        return new DbScriptExecutionResponse(
                execution.getId(), execution.getScriptId(), execution.getDatabaseConfigId(),
                execution.getExecutionNo(), execution.getTriggerType(), execution.getReleaseApplicationId(),
                execution.getStatus(), execution.getStartedTime(), execution.getEndTime(),
                execution.getDurationMs(), execution.getExecutedBy(), operatorName, execution.getResultMessage());
    }

    /** 规范可为空的文本字段。 */
    private String normalizeOptionalText(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
