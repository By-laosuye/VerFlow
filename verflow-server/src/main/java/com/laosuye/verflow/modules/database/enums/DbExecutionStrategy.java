package com.laosuye.verflow.modules.database.enums;

/**
 * 数据库脚本执行策略。
 * 事务型脚本全部成功后再提交，非事务脚本逐条自动提交，无法安全识别的脚本禁止执行。
 *
 * @author laosuye
 * @date 2026-12-16
 */
public enum DbExecutionStrategy {

    /** 事务执行，失败时回滚。 */
    TRANSACTIONAL("TRANSACTIONAL", "事务执行，失败自动回滚"),
    /** 自动提交，失败不可自动回滚。 */
    AUTO_COMMIT("AUTO_COMMIT", "自动提交，失败不可自动回滚"),
    /** 解析失败或存在无法识别的语句，禁止执行。 */
    REJECTED("REJECTED", "脚本解析失败，禁止执行");

    /** 接口返回的执行策略编码。 */
    private final String code;
    /** 页面展示文案。 */
    private final String label;

    DbExecutionStrategy(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 获取策略编码。 */
    public String getCode() {
        return code;
    }

    /** 获取展示文案。 */
    public String getLabel() {
        return label;
    }
}
