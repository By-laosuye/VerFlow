package com.laosuye.verflow.modules.database.service;

import com.laosuye.verflow.modules.database.dto.DbScriptExecutionPlanResponse;
import com.laosuye.verflow.modules.database.dto.DbScriptStatementPlan;
import com.laosuye.verflow.modules.database.entity.DatabaseConfig;
import com.laosuye.verflow.modules.database.entity.DbScript;
import com.laosuye.verflow.modules.database.enums.DbExecutionStrategy;
import com.laosuye.verflow.modules.database.mapper.DbScriptMapper;
import jakarta.annotation.Resource;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 数据库脚本执行计划服务。
 * 解析脚本内容并生成只读预览，不连接目标库、不执行任何 SQL。
 *
 * @author laosuye
 * @date 2026-12-16
 */
@Service
public class DbScriptExecutionPlanService {

    /** 脚本文本访问对象。 */
    @Resource
    private DbScriptMapper dbScriptMapper;
    /** 脚本文本解析器。 */
    @Autowired
    private SqlScriptParser sqlScriptParser;
    /** 数据库配置服务，用于补齐目标库展示信息。 */
    @Autowired
    private DatabaseConfigService databaseConfigService;

    /**
     * 按脚本主键生成执行计划。
     *
     * @param scriptId 脚本主键
     * @return 执行计划预览
     */
    public DbScriptExecutionPlanResponse build(Long scriptId) {
        DbScript script = dbScriptMapper.selectById(scriptId);
        if (script == null) {
            throw new IllegalArgumentException("数据库脚本不存在或已删除");
        }
        DatabaseConfig config = databaseConfigService.getRequired(script.getDatabaseConfigId());
        List<DbScriptStatementPlan> statements = sqlScriptParser.parse(script.getSqlContent());
        DbExecutionStrategy strategy = sqlScriptParser.resolveStrategy(statements);
        List<String> warnings = buildWarnings(config, statements, strategy);
        boolean canExecute = strategy != DbExecutionStrategy.REJECTED;
        return new DbScriptExecutionPlanResponse(
                script.getId(),
                config.getId(),
                config.getConfigName(),
                config.getDatabaseName(),
                config.getDatabaseType(),
                databaseConfigService.isProduction(config),
                statements.size(),
                strategy.getCode(),
                strategy.getLabel(),
                canExecute,
                warnings,
                statements);
    }

    /**
     * 按文本片段直接生成执行计划，供一键执行批量预览复用。
     *
     * @param scriptId 脚本主键
     * @param sqlContent 脚本文本
     * @param config 关联数据库配置
     * @return 执行计划预览
     */
    public DbScriptExecutionPlanResponse build(Long scriptId, String sqlContent, DatabaseConfig config) {
        List<DbScriptStatementPlan> statements = sqlScriptParser.parse(sqlContent);
        DbExecutionStrategy strategy = sqlScriptParser.resolveStrategy(statements);
        List<String> warnings = buildWarnings(config, statements, strategy);
        return new DbScriptExecutionPlanResponse(
                scriptId,
                config.getId(),
                config.getConfigName(),
                config.getDatabaseName(),
                config.getDatabaseType(),
                databaseConfigService.isProduction(config),
                statements.size(),
                strategy.getCode(),
                strategy.getLabel(),
                strategy != DbExecutionStrategy.REJECTED,
                warnings,
                statements);
    }

    /** 汇总执行计划级提示。 */
    private List<String> buildWarnings(DatabaseConfig config, List<DbScriptStatementPlan> statements,
            DbExecutionStrategy strategy) {
        List<String> warnings = new ArrayList<>();
        if (databaseConfigService.isProduction(config)) {
            warnings.add("目标库识别为生产库，执行前必须二次确认");
        }
        for (DbScriptStatementPlan statement : statements) {
            if (statement.warning() != null && !statement.warning().isBlank()) {
                warnings.add("第 " + statement.sequence() + " 条：" + statement.warning());
            }
        }
        if (strategy == DbExecutionStrategy.AUTO_COMMIT) {
            warnings.add("当前脚本包含结构变更或对象定义，失败后无法自动回滚");
        }
        if (strategy == DbExecutionStrategy.REJECTED) {
            warnings.add("脚本为空、拆分失败或包含未识别语句，已禁止执行");
        }
        return warnings;
    }
}
