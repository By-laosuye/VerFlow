package com.laosuye.verflow.modules.database.enums;

/**
 * 数据库脚本语句类型，用于决定事务策略和执行前风险提示。
 *
 * @author laosuye
 * @date 2026-12-16
 */
public enum DbScriptStatementType {

    /** 数据操作语句，可纳入事务。 */
    DML("DML", "数据操作"),
    /** 数据定义语句，通常隐式提交，不能纳入事务。 */
    DDL("DDL", "结构变更"),
    /** 存储过程、函数或触发器定义，内部可能包含分号。 */
    OBJECT_DEFINITION("OBJECT_DEFINITION", "对象定义"),
    /** 只读查询，可出现在事务中。 */
    READ_ONLY("READ_ONLY", "只读查询"),
    /** 无法识别的语句，禁止自动执行。 */
    UNKNOWN("UNKNOWN", "未识别");

    /** 接口返回编码。 */
    private final String code;
    /** 页面展示文案。 */
    private final String label;

    DbScriptStatementType(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 获取类型编码。 */
    public String getCode() {
        return code;
    }

    /** 获取展示文案。 */
    public String getLabel() {
        return label;
    }
}
