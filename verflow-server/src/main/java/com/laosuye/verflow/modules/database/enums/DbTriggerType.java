package com.laosuye.verflow.modules.database.enums;

/**
 * 数据库脚本触发方式。
 *
 * @author laosuye
 */
public enum DbTriggerType {

    /** 页面手动执行。 */
    MANUAL("MANUAL"),
    /** 发布流程自动执行。 */
    RELEASE("RELEASE");

    private final String value;

    DbTriggerType(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }
}
