package com.laosuye.verflow.modules.database.service;

import com.laosuye.verflow.modules.database.dto.DbScriptStatementPlan;
import com.laosuye.verflow.modules.database.enums.DbExecutionStrategy;
import com.laosuye.verflow.modules.database.enums.DbScriptStatementType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/**
 * 数据库脚本文本解析器。
 * 只做执行计划所需的轻量拆分与语句分类：跳过字符串和注释中的分号，保留对象定义中的分号，
 * 无法可靠识别的语句统一标记为未识别，避免执行端误判风险。
 *
 * @author laosuye
 * @date 2026-12-16
 */
@Component
public class SqlScriptParser {

    /** 对象定义前缀集合，匹配后整段保留，不按内部分号拆分。 */
    private static final List<String> OBJECT_PREFIXES = List.of(
            "CREATE PROCEDURE", "CREATE FUNCTION", "CREATE TRIGGER", "CREATE OR REPLACE PROCEDURE",
            "CREATE OR REPLACE FUNCTION", "CREATE OR REPLACE TRIGGER");

    /** DDL 起始关键字集合。 */
    private static final List<String> DDL_PREFIXES = List.of(
            "CREATE", "ALTER", "DROP", "TRUNCATE", "RENAME", "COMMENT");

    /** DML 起始关键字集合。 */
    private static final List<String> DML_PREFIXES = List.of(
            "INSERT", "UPDATE", "DELETE", "REPLACE", "MERGE", "UPSERT");

    /** 只读语句起始关键字集合。 */
    private static final List<String> READ_ONLY_PREFIXES = List.of(
            "SELECT", "WITH", "SHOW", "EXPLAIN", "DESC", "DESCRIBE", "USE");

    /** 高风险语句关键字，用于执行计划提示。 */
    private static final List<String> HIGH_RISK_PREFIXES = List.of(
            "DROP", "TRUNCATE", "RENAME", "ALTER");

    /** 会话控制语句，保持自动提交行为，不纳入事务脚本。 */
    private static final List<String> AUTO_COMMIT_PREFIXES = List.of(
            "GRANT", "REVOKE", "CALL", "DO", "VACUUM", "ANALYZE", "BEGIN", "COMMIT", "ROLLBACK");

    /**
     * 解析脚本文本，返回语句明细。
     *
     * @param sqlContent 脚本文本
     * @return 语句明细列表
     */
    public List<DbScriptStatementPlan> parse(String sqlContent) {
        List<String> rawStatements = split(sqlContent);
        List<DbScriptStatementPlan> statements = new ArrayList<>();
        for (int index = 0; index < rawStatements.size(); index++) {
            String sql = rawStatements.get(index);
            DbScriptStatementType type = classify(sql);
            String riskLevel = resolveRiskLevel(type, sql);
            String warning = resolveWarning(type, sql);
            statements.add(new DbScriptStatementPlan(index + 1, type.getCode(), type.getLabel(),
                    sql, riskLevel, warning));
        }
        return statements;
    }

    /**
     * 按语句明细推导执行策略。
     *
     * @param statements 语句明细
     * @return 执行策略
     */
    public DbExecutionStrategy resolveStrategy(List<DbScriptStatementPlan> statements) {
        if (statements.isEmpty()) {
            return DbExecutionStrategy.REJECTED;
        }
        boolean transactional = true;
        for (DbScriptStatementPlan statement : statements) {
            DbScriptStatementType type = DbScriptStatementType.valueOf(statement.statementType());
            if (type == DbScriptStatementType.UNKNOWN) {
                return DbExecutionStrategy.REJECTED;
            }
            if (type == DbScriptStatementType.DDL || type == DbScriptStatementType.OBJECT_DEFINITION) {
                transactional = false;
            }
        }
        return transactional ? DbExecutionStrategy.TRANSACTIONAL : DbExecutionStrategy.AUTO_COMMIT;
    }

    /**
     * 按字符扫描拆分 SQL 语句。
     * 字符串、标识符和注释内部的分号不作为分隔符；对象定义整段保留。
     *
     * @param sqlContent 脚本文本
     * @return 语句文本列表
     */
    private List<String> split(String sqlContent) {
        List<String> statements = new ArrayList<>();
        if (sqlContent == null || sqlContent.isBlank()) {
            return statements;
        }
        StringBuilder current = new StringBuilder();
        boolean singleQuote = false;
        boolean doubleQuote = false;
        boolean backtick = false;
        boolean lineComment = false;
        boolean blockComment = false;
        boolean objectDefinition = false;
        char previous = 0;
        for (int index = 0; index < sqlContent.length(); index++) {
            char character = sqlContent.charAt(index);
            char next = index + 1 < sqlContent.length() ? sqlContent.charAt(index + 1) : 0;

            if (lineComment) {
                current.append(character);
                if (character == '\n' || character == '\r') {
                    lineComment = false;
                }
                previous = character;
                continue;
            }
            if (blockComment) {
                current.append(character);
                if (previous == '*' && character == '/') {
                    blockComment = false;
                }
                previous = character;
                continue;
            }
            if (singleQuote) {
                current.append(character);
                if (character == '\'') {
                    if (next == '\'') {
                        current.append(next);
                        index++;
                        previous = '\'';
                    } else {
                        singleQuote = false;
                    }
                }
                previous = character;
                continue;
            }
            if (doubleQuote) {
                current.append(character);
                if (character == '"') {
                    if (next == '"') {
                        current.append(next);
                        index++;
                        previous = '"';
                    } else {
                        doubleQuote = false;
                    }
                }
                previous = character;
                continue;
            }
            if (backtick) {
                current.append(character);
                if (character == '`') {
                    backtick = false;
                }
                previous = character;
                continue;
            }

            if (character == '-' && next == '-') {
                lineComment = true;
                current.append(character);
                previous = character;
                continue;
            }
            if (character == '/' && next == '*') {
                blockComment = true;
                current.append(character);
                previous = character;
                continue;
            }
            if (character == '\'') {
                singleQuote = true;
                current.append(character);
                previous = character;
                continue;
            }
            if (character == '"') {
                doubleQuote = true;
                current.append(character);
                previous = character;
                continue;
            }
            if (character == '`') {
                backtick = true;
                current.append(character);
                previous = character;
                continue;
            }

            if (character == ';') {
                if (objectDefinition) {
                    // 对象定义中的分号按普通字符保留，只有语句末尾才结束整段定义。
                    current.append(character);
                    previous = character;
                    continue;
                } else {
                    String candidate = current.toString().strip();
                    if (!candidate.isEmpty()) {
                        statements.add(candidate);
                    }
                    current.setLength(0);
                }
                previous = character;
                continue;
            }

            current.append(character);
            if (Character.isWhitespace(character)) {
                previous = character;
                continue;
            }
            if (objectDefinition) {
                previous = character;
                continue;
            }
            String normalized = current.toString().stripLeading().toUpperCase(Locale.ROOT);
            if (OBJECT_PREFIXES.stream().anyMatch(normalized::startsWith)) {
                objectDefinition = true;
            }
            previous = character;
        }
        String candidate = current.toString().strip();
        if (!candidate.isEmpty()) {
            statements.add(candidate);
        }
        return statements;
    }

    /** 按起始关键字识别语句类型。 */
    private DbScriptStatementType classify(String sql) {
        String normalized = stripLeadingNoise(sql).toUpperCase(Locale.ROOT);
        if (OBJECT_PREFIXES.stream().anyMatch(normalized::startsWith)) {
            return DbScriptStatementType.OBJECT_DEFINITION;
        }
        if (startsWith(normalized, HIGH_RISK_PREFIXES)) {
            return DbScriptStatementType.DDL;
        }
        if (startsWith(normalized, DDL_PREFIXES)) {
            return DbScriptStatementType.DDL;
        }
        if (startsWith(normalized, AUTO_COMMIT_PREFIXES)) {
            return DbScriptStatementType.DDL;
        }
        if (startsWith(normalized, DML_PREFIXES)) {
            return DbScriptStatementType.DML;
        }
        if (startsWith(normalized, READ_ONLY_PREFIXES)) {
            return DbScriptStatementType.READ_ONLY;
        }
        return DbScriptStatementType.UNKNOWN;
    }

    /** 生成语句级风险等级。 */
    private String resolveRiskLevel(DbScriptStatementType type, String sql) {
        if (type == DbScriptStatementType.UNKNOWN) {
            return "UNKNOWN";
        }
        if (requiresAutoCommit(type)) {
            return "HIGH";
        }
        String normalized = stripLeadingNoise(sql).toUpperCase(Locale.ROOT);
        if (containsUnboundedDeleteOrUpdate(normalized)) {
            return "HIGH";
        }
        return "NORMAL";
    }

    /** 生成语句级提示。 */
    private String resolveWarning(DbScriptStatementType type, String sql) {
        if (type == DbScriptStatementType.UNKNOWN) {
            return "无法识别语句类型，已禁止执行";
        }
        if (type == DbScriptStatementType.OBJECT_DEFINITION) {
            return "对象定义可能包含内部分号，失败不可自动回滚";
        }
        if (type == DbScriptStatementType.DDL) {
            return "结构变更通常隐式提交，失败不可自动回滚";
        }
        String normalized = stripLeadingNoise(sql).toUpperCase(Locale.ROOT);
        if (containsUnboundedDeleteOrUpdate(normalized)) {
            return "未发现 WHERE 条件，请确认是否影响全表";
        }
        return null;
    }

    /** 判断语句类型是否必须采用自动提交策略。 */
    private boolean requiresAutoCommit(DbScriptStatementType type) {
        return type == DbScriptStatementType.DDL || type == DbScriptStatementType.OBJECT_DEFINITION;
    }

    /** 判断文本是否以给定关键字之一开头。 */
    private boolean startsWith(String normalized, List<String> prefixes) {
        for (String prefix : prefixes) {
            if (normalized.startsWith(prefix + " ") || normalized.equals(prefix)) {
                return true;
            }
        }
        return false;
    }

    /** 粗粒度识别无 WHERE 条件的 DELETE / UPDATE，仅作为提示，不影响执行判定。 */
    private boolean containsUnboundedDeleteOrUpdate(String normalized) {
        return (normalized.startsWith("DELETE ") && !normalized.contains("WHERE"))
                || (normalized.startsWith("UPDATE ") && !normalized.contains("WHERE"));
    }

    /** 去掉前置注释和空白，便于按关键字分类。 */
    private String stripLeadingNoise(String sql) {
        String value = sql == null ? "" : sql.stripLeading();
        boolean changed = true;
        while (changed && !value.isEmpty()) {
            changed = false;
            if (value.startsWith("--")) {
                int lineEnd = value.indexOf('\n');
                value = lineEnd < 0 ? "" : value.substring(lineEnd + 1).stripLeading();
                changed = true;
            } else if (value.startsWith("/*")) {
                int blockEnd = value.indexOf("*/");
                value = blockEnd < 0 ? "" : value.substring(blockEnd + 2).stripLeading();
                changed = true;
            }
        }
        return value;
    }
}
