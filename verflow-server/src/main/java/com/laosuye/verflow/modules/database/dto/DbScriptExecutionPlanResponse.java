package com.laosuye.verflow.modules.database.dto;

import java.util.List;

/**
 * 数据库脚本执行计划响应，展示执行前解析结果和风险提示。
 * 本响应只承载只读预览结果，不包含任何数据库凭据或敏感连接信息。
 *
 * @param scriptId 脚本主键
 * @param databaseConfigId 数据库配置主键
 * @param databaseConfigName 数据库配置名称
 * @param databaseName 目标库名称
 * @param databaseType 数据库类型编码
 * @param production 是否识别为生产库
 * @param statementCount 语句数量
 * @param strategy 执行策略编码
 * @param strategyLabel 执行策略展示名称
 * @param canExecute 是否允许执行
 * @param warnings 执行计划级风险提示
 * @param statements 语句明细
 * @author laosuye
 * @date 2026-12-16
 */
public record DbScriptExecutionPlanResponse(
        Long scriptId,
        Long databaseConfigId,
        String databaseConfigName,
        String databaseName,
        String databaseType,
        boolean production,
        int statementCount,
        String strategy,
        String strategyLabel,
        boolean canExecute,
        List<String> warnings,
        List<DbScriptStatementPlan> statements) {
}
