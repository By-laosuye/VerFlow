package com.laosuye.verflow.modules.database.dto;

/**
 * 脚本执行计划中的单条语句说明。
 *
 * @param sequence 语句序号，从 1 开始
 * @param statementType 语句类型编码
 * @param statementTypeLabel 语句类型展示名称
 * @param sql 解析后的 SQL 文本
 * @param riskLevel 风险等级：NORMAL、HIGH、UNKNOWN
 * @param warning 语句级风险提示，可为空
 * @author laosuye
 * @date 2026-12-16
 */
public record DbScriptStatementPlan(
        int sequence,
        String statementType,
        String statementTypeLabel,
        String sql,
        String riskLevel,
        String warning) {
}
