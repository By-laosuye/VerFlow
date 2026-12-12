package com.laosuye.verflow.modules.scheduler.enums;

/**
 * 定时任务的调度状态,取值沿用平台统一任务状态,避免引入第二套状态枚举。
 * 调度状态与业务状态分离:任务成功只表示触发动作完成,不代表业务最终成功。
 *
 * @author laosuye
 */
public enum ScheduledTaskStatus {

    /** 待排队,页面展示为待执行;重试等待也使用本状态,由下次重试时间区分。 */
    WAITING("待排队", "待执行"),
    /** 执行中,表示已被调度线程领取并派发,尚未回写结果。 */
    RUNNING("执行中", "执行中"),
    /** 成功,触发动作已完成。 */
    SUCCESS("成功", "成功"),
    /** 失败,重试耗尽或遇到不可重试错误。 */
    FAILED("失败", "失败"),
    /** 已取消,用户取消或前置条件不满足被跳过。 */
    CANCELLED("已取消", "已取消"),
    /** 超时,预留状态,当前调度内核不主动产生。 */
    TIMEOUT("超时", "超时");

    /** 数据库与接口使用的状态取值。 */
    private final String value;
    /** 页面展示文案。 */
    private final String label;

    ScheduledTaskStatus(String value, String label) {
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

    /** 按状态取值返回页面展示文案,未知取值原样返回,兼容历史数据。 */
    public static String labelOf(String value) {
        for (ScheduledTaskStatus status : values()) {
            if (status.value.equals(value)) return status.label;
        }
        return value;
    }
}
