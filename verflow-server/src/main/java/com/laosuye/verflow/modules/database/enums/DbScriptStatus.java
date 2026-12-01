package com.laosuye.verflow.modules.database.enums;

/**
 * 数据库脚本状态：未同步、已同步、失败三态，执行中仅作为执行期瞬时态。
 *
 * @author laosuye
 */
public enum DbScriptStatus {

    /** 未同步，等待或允许执行。 */
    PENDING("未同步"),
    /** 正在执行，仅执行期间短暂存在。 */
    RUNNING("执行中"),
    /** 已同步，执行成功或人工标记完成。 */
    SUCCESS("已同步"),
    /** 执行失败，需修正后重试。 */
    FAILED("失败");

    private final String value;

    DbScriptStatus(String value) {
        this.value = value;
    }

    public String getValue() {
        return value;
    }

    /** 判断传入值是否允许手动或批量执行：未同步与失败可执行。 */
    public static boolean isExecutable(String value) {
        return PENDING.value.equals(value) || FAILED.value.equals(value);
    }

    /** 判断传入值是否禁止修改脚本内容：执行中与已同步不可改动。 */
    public static boolean isLocked(String value) {
        return RUNNING.value.equals(value) || SUCCESS.value.equals(value);
    }

    /** 判断是否为未同步状态，一键执行只扫描该状态。 */
    public static boolean isPending(String value) {
        return PENDING.value.equals(value);
    }
}
