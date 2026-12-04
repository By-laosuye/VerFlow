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
    TIMEOUT("超时", "超时"),
    /**
     * 未执行，仅用于目标主机与步骤展示，不会作为发布申请自身的状态流转。
     * 发布在打包、前检查等前置阶段即失败时，主机从未开始部署，
     * 与“执行失败”和“仍在排队”都不同，单独取值避免页面误报为待排队。
     */
    NOT_EXECUTED("未执行", "未执行");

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