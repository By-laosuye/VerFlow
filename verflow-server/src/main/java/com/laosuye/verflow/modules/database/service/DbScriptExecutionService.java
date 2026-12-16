package com.laosuye.verflow.modules.database.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.common.support.CurrentUserProvider;
import com.laosuye.verflow.common.support.LogTextSanitizer;
import com.laosuye.verflow.modules.database.dto.DbScriptBatchResult;
import com.laosuye.verflow.modules.database.dto.DbScriptExecutionResponse;
import com.laosuye.verflow.modules.database.dto.DbScriptLogResponse;
import com.laosuye.verflow.modules.database.dto.DbScriptReleaseResult;
import com.laosuye.verflow.modules.database.dto.DbScriptStatementPlan;
import com.laosuye.verflow.modules.database.entity.DatabaseConfig;
import com.laosuye.verflow.modules.database.entity.DbScript;
import com.laosuye.verflow.modules.database.entity.DbScriptExecution;
import com.laosuye.verflow.modules.database.enums.DbExecutionStrategy;
import com.laosuye.verflow.modules.database.enums.DbScriptStatus;
import com.laosuye.verflow.modules.database.enums.DbTriggerType;
import com.laosuye.verflow.modules.database.mapper.DbScriptExecutionMapper;
import com.laosuye.verflow.modules.database.mapper.DbScriptMapper;
import com.laosuye.verflow.modules.system.service.SysUserService;
import jakarta.annotation.Resource;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 数据库脚本执行服务，负责连接目标库、执行 SQL、写日志与回写状态。
 * 手动执行与发布触发执行共用本服务，区别仅在触发来源和执行编号。
 * 执行日志在内存中收集，按「执行 SQL → 输出结果 → 耗时」输出，执行结束后脱敏写入执行记录的 log_content 字段。
 *
 * @author laosuye
 */
@Service
public class DbScriptExecutionService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DbScriptExecutionService.class);

    /** 执行编号时间格式。 */
    private static final DateTimeFormatter EXECUTION_NO_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    /** 日志行时间格式。 */
    private static final DateTimeFormatter LOG_TIME_FORMAT = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    /** 执行编号白名单，避免非法字符进入执行记录。 */
    private static final String SAFE_EXECUTION_NO = "^[A-Za-z0-9._-]{1,64}$";
    /** JDBC 登录超时秒数。 */
    private static final int LOGIN_TIMEOUT_SECONDS = 10;
    /** 执行结果摘要最大长度，与数据库字段一致。 */
    private static final int MAX_REASON_LENGTH = 500;
    /** 结果表格单列最大显示宽度，避免超长字段撑爆页面。 */
    private static final int MAX_COLUMN_WIDTH = 60;

    /** 脚本数据访问对象。 */
    @Resource
    private DbScriptMapper dbScriptMapper;
    /** 执行记录数据访问对象。 */
    @Resource
    private DbScriptExecutionMapper dbScriptExecutionMapper;
    /** 数据库配置服务，用于读取连接信息。 */
    @Autowired
    private DatabaseConfigService databaseConfigService;
    /** 当前操作用户提供者。 */
    @Autowired
    private CurrentUserProvider currentUserProvider;
    /** 系统用户服务，用于把执行人主键解析为显示名称。 */
    @Autowired
    private SysUserService sysUserService;
    /** 脚本文本解析器，用于执行阶段拆分语句。 */
    @Autowired
    private SqlScriptParser sqlScriptParser;

    /** 页面手动执行单条脚本。 */
    public DbScriptExecutionResponse execute(Long scriptId, boolean confirm) {
        return execute(scriptId, DbTriggerType.MANUAL, null, null, confirm);
    }

    /** 按发布申请查询本次发布的脚本执行记录，供进度页展示逐条结果与日志入口。 */
    public DbScriptReleaseResult findByReleaseApplication(Long releaseApplicationId) {
        List<DbScriptExecution> executions = dbScriptExecutionMapper.selectList(
                Wrappers.<DbScriptExecution>lambdaQuery()
                        .eq(DbScriptExecution::getReleaseApplicationId, releaseApplicationId)
                        .eq(DbScriptExecution::getTriggerType, DbTriggerType.RELEASE.getValue())
                        .orderByAsc(DbScriptExecution::getStartedTime)
                        .orderByAsc(DbScriptExecution::getId));
        if (executions.isEmpty()) return DbScriptReleaseResult.empty();
        Map<Long, LocalDate> scriptDates = new HashMap<>();
        if (!executions.isEmpty()) {
            List<Long> scriptIds = executions.stream().map(DbScriptExecution::getScriptId).distinct().toList();
            dbScriptMapper.selectBatchIds(scriptIds).forEach(script -> scriptDates.put(script.getId(), script.getScriptDate()));
        }
        List<DbScriptReleaseResult.Item> items = executions.stream()
                .map(execution -> new DbScriptReleaseResult.Item(execution.getId(), execution.getScriptId(),
                        scriptDates.get(execution.getScriptId()), execution.getStatus(), execution.getResultMessage()))
                .toList();
        int success = (int) executions.stream().filter(item -> "成功".equals(item.getStatus())).count();
        int failed = (int) executions.stream().filter(item -> "失败".equals(item.getStatus())).count();
        return new DbScriptReleaseResult(executions.size(), success, failed, items);
    }

    /** 查询发布触发的执行记录，供进度页日志抽屉使用。 */
    public List<DbScriptExecutionResponse> listByReleaseApplication(Long releaseApplicationId) {
        return dbScriptExecutionMapper.selectList(Wrappers.<DbScriptExecution>lambdaQuery()
                .eq(DbScriptExecution::getReleaseApplicationId, releaseApplicationId)
                .eq(DbScriptExecution::getTriggerType, DbTriggerType.RELEASE.getValue())
                .orderByAsc(DbScriptExecution::getStartedTime)
                .orderByAsc(DbScriptExecution::getId))
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * 执行指定脚本。
     *
     * @param scriptId 脚本主键
     * @param triggerType 触发方式
     * @param releaseApplicationId 发布触发时关联的发布申请主键
     * @param executionNo 发布触发时复用发布执行编号，手动执行传 null
     * @param confirm 生产环境手动执行的二次确认标记
     * @return 执行记录
     */
    public DbScriptExecutionResponse execute(Long scriptId, DbTriggerType triggerType, Long releaseApplicationId,
            String executionNo, boolean confirm) {
        return executeInternal(scriptId, triggerType, releaseApplicationId, executionNo, confirm, null, true);
    }

    /**
     * 发布流程执行单条脚本：日志逐行回写发布日志，失败不抛异常以便继续后续脚本与主机部署。
     *
     * @param scriptId 脚本主键
     * @param releaseApplicationId 发布申请主键
     * @param executionNo 发布执行编号
     * @param logSink 日志行消费者，可为 null
     * @return 执行记录，失败时状态为“失败”
     */
    public DbScriptExecutionResponse executeForRelease(Long scriptId, Long releaseApplicationId, String executionNo,
            Consumer<String> logSink) {
        return executeInternal(scriptId, DbTriggerType.RELEASE, releaseApplicationId, executionNo, false, logSink, false);
    }

    /** 执行指定脚本的内部实现。 */
    private DbScriptExecutionResponse executeInternal(Long scriptId, DbTriggerType triggerType, Long releaseApplicationId,
            String executionNo, boolean confirm, Consumer<String> logSink, boolean throwOnFailure) {
        DbScript script = requireScript(scriptId);
        if (!DbScriptStatus.isExecutable(script.getStatus())) {
            throw new IllegalArgumentException("仅未同步或执行失败的脚本可以执行");
        }
        DatabaseConfig config = databaseConfigService.getRequired(script.getDatabaseConfigId());
        if (config.getStatus() == null || config.getStatus() != 1) {
            throw new IllegalArgumentException("关联的数据库配置已停用，无法执行脚本");
        }
        if (triggerType == DbTriggerType.MANUAL && databaseConfigService.isProduction(config)
                && !confirm) {
            throw new IllegalArgumentException("生产环境手动执行脚本需要二次确认");
        }
        DbExecutionStrategy strategy = requireExecutableStrategy(script);
        String safeExecutionNo = normalizeExecutionNo(executionNo);
        LocalDateTime startTime = LocalDateTime.now();

        DbScriptExecution execution = new DbScriptExecution();
        execution.setScriptId(script.getId());
        execution.setDatabaseConfigId(config.getId());
        execution.setExecutionNo(safeExecutionNo);
        execution.setTriggerType(triggerType.getValue());
        execution.setReleaseApplicationId(releaseApplicationId);
        execution.setStatus("执行中");
        execution.setStartedTime(startTime);
        execution.setExecutedBy(currentUserProvider.getCurrentUserId());
        dbScriptExecutionMapper.insert(execution);

        markScriptRunning(script, execution.getId());

        ScriptLog log = new ScriptLog(logSink);
        log.line("执行编号：" + safeExecutionNo);
        log.line("脚本：" + script.getScriptDate() + (script.getDescription() == null ? "" : "  " + script.getDescription()));
        log.line("数据库：" + config.getConfigName() + " / " + config.getDatabaseName());
        String errorMessage = null;
        try {
            runSql(config, script, strategy, log);
        } catch (Exception exception) {
            errorMessage = sanitizeMessage(exception);
            log.line("执行失败：" + errorMessage);
        }
        LocalDateTime endTime = LocalDateTime.now();
        long totalCost = Duration.between(startTime, endTime).toMillis();
        if (errorMessage == null) {
            log.line("执行完成，总耗时 " + totalCost + " ms");
        }
        execution.setLogContent(LogTextSanitizer.sanitize(log.content()));
        finishExecution(execution, script, startTime, endTime, totalCost, errorMessage);
        LOGGER.info("数据库脚本执行完成 scriptId={} executionNo={} result={}", script.getId(), safeExecutionNo,
                errorMessage == null ? "成功" : "失败");
        if (errorMessage != null && throwOnFailure) {
            throw new IllegalStateException("脚本“" + script.getScriptDate() + "”执行失败：" + errorMessage);
        }
        return toResponse(execution);
    }

    /**
     * 发布流程执行关联库下全部未同步脚本，按业务日期升序。
     * 单条失败只记录失败结果并继续后续脚本，不阻断后续主机部署；日志逐行回写发布日志。
     *
     * @param databaseConfigId 数据库配置主键
     * @param releaseApplicationId 发布申请主键
     * @param executionNo 发布执行编号
     * @param logSink 日志行消费者，可为 null
     * @return 发布脚本执行汇总
     */
    public DbScriptReleaseResult executeReleasePending(Long databaseConfigId, Long releaseApplicationId,
            String executionNo, Consumer<String> logSink) {
        List<DbScript> scripts = dbScriptMapper.selectList(Wrappers.<DbScript>lambdaQuery()
                .eq(DbScript::getDatabaseConfigId, databaseConfigId)
                .eq(DbScript::getStatus, DbScriptStatus.PENDING.getValue())
                .orderByAsc(DbScript::getScriptDate)
                .orderByAsc(DbScript::getId));
        if (logSink != null) {
            logSink.accept("关联数据库共发现 " + scripts.size() + " 条未同步脚本，开始按顺序执行");
        }
        List<DbScriptReleaseResult.Item> items = new ArrayList<>();
        int successCount = 0;
        int failedCount = 0;
        for (DbScript script : scripts) {
            try {
                DbScriptExecutionResponse response = executeForRelease(script.getId(), releaseApplicationId,
                        executionNo, logSink);
                items.add(new DbScriptReleaseResult.Item(response.id(), script.getId(), script.getScriptDate(),
                        response.status(), response.resultMessage()));
                if ("成功".equals(response.status())) successCount++;
                else failedCount++;
            } catch (Exception exception) {
                failedCount++;
                String reason = sanitizeMessage(exception);
                if (logSink != null) {
                    logSink.accept("脚本“" + script.getScriptDate() + "”执行异常：" + reason);
                }
                LOGGER.warn("发布触发数据库脚本执行异常 scriptId={} releaseApplicationId={} reason={}",
                        script.getId(), releaseApplicationId, reason);
            }
        }
        if (logSink != null) {
            logSink.accept("数据库脚本执行结束：成功 " + successCount + " 条，失败 " + failedCount + " 条");
            if (failedCount > 0) {
                logSink.accept("存在执行失败的数据库脚本，仍将继续部署主机；请到数据库脚本菜单修改后重新执行");
            }
        }
        return new DbScriptReleaseResult(scripts.size(), successCount, failedCount, items);
    }

    /**
     * 一键执行全部未同步脚本，按业务日期升序逐条执行，单条失败不阻断后续脚本。
     * 每条脚本走各自的关联数据库配置；生产库需调用方先行二次确认并把 confirm 置为 true。
     *
     * @param scripts 未同步脚本列表，由调用方按日期升序传入
     * @param confirm 生产库二次确认标记
     * @return 批量执行结果，含逐条明细
     */
    public DbScriptBatchResult executeBatch(List<DbScript> scripts, boolean confirm) {
        List<DbScriptBatchResult.Item> items = new ArrayList<>();
        int successCount = 0;
        int failedCount = 0;
        for (DbScript script : scripts) {
            requireExecutableStrategy(script);
        }
        for (DbScript script : scripts) {
            DatabaseConfig config = databaseConfigService.getRequired(script.getDatabaseConfigId());
            String configName = config == null ? null : config.getConfigName();
            try {
                DbScriptExecutionResponse result = execute(script.getId(), DbTriggerType.MANUAL, null, null, confirm);
                successCount++;
                items.add(new DbScriptBatchResult.Item(script.getId(), script.getScriptDate(), script.getProvider(),
                        script.getDescription(), configName, true, result.executionNo(), "执行成功"));
            } catch (Exception exception) {
                failedCount++;
                items.add(new DbScriptBatchResult.Item(script.getId(), script.getScriptDate(), script.getProvider(),
                        script.getDescription(), configName, false, null, sanitizeMessage(exception)));
                LOGGER.warn("一键执行脚本失败 scriptId={} reason={}", script.getId(), exception.getMessage());
            }
        }
        return new DbScriptBatchResult(scripts.size(), successCount, failedCount, items);
    }

    /** 判断脚本列表中是否包含生产库，供一键执行前提示二次确认。 */
    public boolean hasProductionConfig(List<DbScript> scripts) {
        for (DbScript script : scripts) {
            DatabaseConfig config = databaseConfigService.getRequired(script.getDatabaseConfigId());
            if (databaseConfigService.isProduction(config)) return true;
        }
        return false;
    }

    /** 读取执行日志，正文直接来自执行记录。 */
    public DbScriptLogResponse readLog(DbScriptExecution execution) {
        String content = logContent(execution);
        return new DbScriptLogResponse(execution.getExecutionNo(), content,
                content.getBytes(StandardCharsets.UTF_8).length, execution.getResultMessage());
    }

    /** 读取日志字节，供下载接口使用。 */
    public byte[] readLogBytes(DbScriptExecution execution) {
        return logContent(execution).getBytes(StandardCharsets.UTF_8);
    }

    /** 取已清洗的日志正文，兼容历史空值。 */
    private String logContent(DbScriptExecution execution) {
        return LogTextSanitizer.sanitize(execution.getLogContent() == null ? "" : execution.getLogContent());
    }

    /**
     * 连接目标库并按执行策略逐条执行 SQL。
     * 事务型脚本全部成功后再提交，任一条失败时回滚；自动提交脚本保留原有逐条执行行为。
     */
    private void runSql(DatabaseConfig config, DbScript script, DbExecutionStrategy strategy, ScriptLog log)
            throws Exception {
        Class.forName(config.getDriverClass() == null ? "com.mysql.cj.jdbc.Driver" : config.getDriverClass());
        DriverManager.setLoginTimeout(LOGIN_TIMEOUT_SECONDS);
        long connectStart = System.nanoTime();
        try (Connection connection = DriverManager.getConnection(config.getJdbcUrl(), config.getUsername(),
                databaseConfigService.decryptPassword(config))) {
            log.line("连接成功，耗时 " + (System.nanoTime() - connectStart) / 1_000_000 + " ms");
            List<DbScriptStatementPlan> statements = sqlScriptParser.parse(script.getSqlContent());
            log.line("[计划] 事务策略=" + strategy.getCode() + "，语句数=" + statements.size());
            boolean transactional = strategy == DbExecutionStrategy.TRANSACTIONAL;
            if (transactional) {
                connection.setAutoCommit(false);
            }
            try {
                for (DbScriptStatementPlan statement : statements) {
                    executeStatement(connection, statement, statements.size(), log);
                }
                if (transactional) {
                    connection.commit();
                    log.line("[提交] 全部语句执行成功，事务已提交");
                }
            } catch (Exception exception) {
                if (transactional) {
                    rollbackQuietly(connection, log);
                }
                throw exception;
            } finally {
                if (transactional) {
                    restoreAutoCommitQuietly(connection, log);
                }
            }
        }
    }

    /** 执行单条语句并记录类型、风险、结果和耗时。 */
    private void executeStatement(Connection connection, DbScriptStatementPlan statement, int total,
            ScriptLog log) throws Exception {
        String prefix = "[SQL-" + statement.sequence() + "/" + total + "] ";
        log.line(prefix + "类型=" + statement.statementType() + "，风险=" + statement.riskLevel());
        if (statement.warning() != null && !statement.warning().isBlank()) {
            log.line(prefix + "提示：" + statement.warning());
        }
        log.line(prefix + "执行 SQL：" + statement.sql());
        long sqlStart = System.nanoTime();
        try (Statement statementObject = connection.createStatement()) {
            boolean hasResultSet = statementObject.execute(statement.sql());
            if (hasResultSet) {
                log.line(prefix + "输出结果：");
                printResultSet(statementObject.getResultSet(), log);
            } else {
                log.line(prefix + "影响行数：" + statementObject.getUpdateCount());
            }
        }
        log.line(prefix + "耗时 " + (System.nanoTime() - sqlStart) / 1_000_000 + " ms");
    }

    /** 事务失败时回滚，并把回滚结果写入执行日志。 */
    private void rollbackQuietly(Connection connection, ScriptLog log) {
        try {
            connection.rollback();
            log.line("[回滚] 执行失败，已回滚全部已执行语句");
        } catch (SQLException exception) {
            log.line("[回滚] 回滚失败：" + sanitizeMessage(exception));
        }
    }

    /** 恢复自动提交设置，避免连接关闭前的状态污染。 */
    private void restoreAutoCommitQuietly(Connection connection, ScriptLog log) {
        try {
            connection.setAutoCommit(true);
        } catch (SQLException exception) {
            log.line("[连接] 恢复自动提交失败：" + sanitizeMessage(exception));
        }
    }

    /** 执行前重新解析脚本，阻止空脚本、拆分失败和未识别语句。 */
    private DbExecutionStrategy requireExecutableStrategy(DbScript script) {
        List<DbScriptStatementPlan> statements = sqlScriptParser.parse(script.getSqlContent());
        DbExecutionStrategy strategy = sqlScriptParser.resolveStrategy(statements);
        if (strategy == DbExecutionStrategy.REJECTED) {
            throw new IllegalArgumentException("脚本解析失败或包含未识别语句，禁止执行");
        }
        return strategy;
    }

    /** 保留简单拆分入口，当前执行链路统一使用解析器结果。 */
    private List<String> splitSql(String sqlContent) {
        return sqlScriptParser.parse(sqlContent).stream()
                .map(DbScriptStatementPlan::sql)
                .toList();
    }

    /** 把查询结果输出成列宽对齐的表格，避免每个字段单独一行。 */
    private void printResultSet(ResultSet resultSet, ScriptLog log) throws SQLException {
        ResultSetMetaData meta = resultSet.getMetaData();
        int columns = meta.getColumnCount();
        List<String> headers = new ArrayList<>();
        int[] widths = new int[columns];
        for (int index = 1; index <= columns; index++) {
            String label = meta.getColumnLabel(index);
            headers.add(label);
            widths[index - 1] = Math.min(label.length(), MAX_COLUMN_WIDTH);
        }
        List<List<String>> rows = new ArrayList<>();
        while (resultSet.next()) {
            List<String> row = new ArrayList<>();
            for (int index = 1; index <= columns; index++) {
                String value = resultSet.getString(index);
                value = value == null ? "NULL" : value;
                row.add(value);
                widths[index - 1] = Math.min(Math.max(widths[index - 1], value.length()), MAX_COLUMN_WIDTH);
            }
            rows.add(row);
        }
        log.line(formatRow(headers, widths));
        for (List<String> row : rows) {
            log.line(formatRow(row, widths));
        }
    }

    /** 按各列宽度拼接一行，超长内容截断。 */
    private String formatRow(List<String> values, int[] widths) {
        StringBuilder builder = new StringBuilder("  ");
        for (int index = 0; index < values.size(); index++) {
            if (index > 0) builder.append("  ");
            String value = values.get(index);
            if (value.length() > widths[index]) value = value.substring(0, widths[index]);
            builder.append(value);
            for (int space = value.length(); space < widths[index]; space++) builder.append(' ');
        }
        return builder.toString().stripTrailing();
    }

    /** 更新脚本状态为执行中。 */
    private void markScriptRunning(DbScript script, Long executionId) {
        script.setStatus(DbScriptStatus.RUNNING.getValue());
        script.setLastExecutionId(executionId);
        script.setExecutionCount((script.getExecutionCount() == null ? 0 : script.getExecutionCount()) + 1);
        dbScriptMapper.updateById(script);
    }

    /** 执行结束后统一回写执行记录与脚本状态，日志正文随记录一并落库。 */
    private void finishExecution(DbScriptExecution execution, DbScript script, LocalDateTime startTime,
            LocalDateTime endTime, long totalCost, String errorMessage) {
        execution.setEndTime(endTime);
        execution.setDurationMs(totalCost);
        if (errorMessage == null) {
            execution.setStatus("成功");
            execution.setResultMessage("脚本执行成功");
            script.setStatus(DbScriptStatus.SUCCESS.getValue());
        } else {
            execution.setStatus("失败");
            execution.setResultMessage(errorMessage.substring(0, Math.min(errorMessage.length(), MAX_REASON_LENGTH)));
            script.setStatus(DbScriptStatus.FAILED.getValue());
        }
        dbScriptExecutionMapper.updateById(execution);
        dbScriptMapper.updateById(script);
    }

    /** 获取存在且未删除的脚本。 */
    private DbScript requireScript(Long scriptId) {
        DbScript script = dbScriptMapper.selectById(scriptId);
        if (script == null) {
            throw new IllegalArgumentException("数据库脚本不存在或已删除");
        }
        return script;
    }

    /** 生成或校验执行编号，并限制为安全字符。 */
    private String normalizeExecutionNo(String executionNo) {
        if (executionNo != null && executionNo.matches(SAFE_EXECUTION_NO)) return executionNo;
        if (executionNo != null) throw new IllegalArgumentException("发布执行编号格式非法");
        return "MAN-" + LocalDateTime.now().format(EXECUTION_NO_FORMAT) + "-"
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }

    /** 清洗异常消息，避免连接串或敏感信息进入页面与数据库。 */
    private String sanitizeMessage(Exception exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) return exception.getClass().getSimpleName();
        String cleaned = LogTextSanitizer.sanitize(message).replaceAll("[\\r\\n]+", " ");
        return cleaned.substring(0, Math.min(cleaned.length(), 300));
    }

    /** 执行记录转换。 */
    private DbScriptExecutionResponse toResponse(DbScriptExecution execution) {
        return new DbScriptExecutionResponse(
                execution.getId(), execution.getScriptId(), execution.getDatabaseConfigId(),
                execution.getExecutionNo(), execution.getTriggerType(), execution.getReleaseApplicationId(),
                execution.getStatus(), execution.getStartedTime(), execution.getEndTime(),
                execution.getDurationMs(), execution.getExecutedBy(),
                sysUserService.resolveName(execution.getExecutedBy()), execution.getResultMessage());
    }

    /** 简单的带时间戳日志写入器，最终脱敏在落库前统一处理。 */
    private static final class ScriptLog {

        private final StringBuilder buffer = new StringBuilder();
        /** 发布场景下的日志行消费者，逐行镜像到发布日志。 */
        private final Consumer<String> sink;

        private ScriptLog(Consumer<String> sink) {
            this.sink = sink;
        }

        /** 写入一行带时间戳的日志。 */
        private void line(String message) {
            String line = '[' + LocalDateTime.now().format(LOG_TIME_FORMAT) + "] " + message;
            buffer.append(line).append('\n');
            if (sink != null) {
                sink.accept(line);
            }
        }

        /** 返回完整日志文本。 */
        private String content() {
            return buffer.toString();
        }
    }
}
