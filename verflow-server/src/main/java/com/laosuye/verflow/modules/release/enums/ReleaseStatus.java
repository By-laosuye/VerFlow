package com.laosuye.verflow.modules.release.enums;

/**
 * 发布申请状态,底层取值沿用平台统一任务状态,避免引入第二套状态枚举。
 * 本期新建申请固定为待排队,页面展示为待执行。
 *
 * @author laosuye
 */
public enum ReleaseStatus {

    /** 待排队,页面展示为待执行。 */
    WAITING("待排队", "待执行"),
    /** 执行中。 */
    RUNNING("执行中", "执行中"),
    /** 成功。 */
    SUCCESS("成功", "成功"),
    /** 失败。 */
    FAILED("失败", "失败"),
    /** 已取消。 */
    CANCELLED("已取消", "已取消"),
    /** 超时。 */
    TIMEOUT("超时", "超时");

    /** 数据库统一任务状态取值。 */
    private final String value;
    /** 页面展示文案。 */
    private final String label;

    ReleaseStatus(String value, String label) {
        this.value = value;
        this.label = label;
    }

    /** 获取数据库统一任务状态取值。 */
    public String getValue() {
        return value;
    }

    /** 获取页面展示文案。 */
    public String getLabel() {
        return label;
    }

    /** 按状态取值返回页面展示文案,未知取值原样返回,避免历史数据展示异常。 */
    public static String labelOf(String value) {
        for (ReleaseStatus status : values()) {
            if (status.value.equals(value)) return status.label;
        }
        return value;
    }
}