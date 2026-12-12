package com.laosuye.verflow.modules.scheduler.enums;

/**
 * 定时任务执行日志结果。与调度状态分开:同一调度状态下可有成功、跳过、重试等不同执行结果。
 *
 * @author laosuye
 */
public enum ScheduledTaskLogResult {

    /** 触发动作成功完成。 */
    SUCCESS("SUCCESS", "成功"),
    /** 可重试失败,等待下次退避执行。 */
    RETRY("RETRY", "待重试"),
    /** 前置条件不满足,本次跳过,任务继续按周期运行。 */
    SKIPPED("SKIPPED", "已跳过"),
    /** 不可重试失败,任务进入失败终态。 */
    FAILED("FAILED", "失败"),
    /** 任务类型未注册,内核无法派发。 */
    UNREGISTERED("UNREGISTERED", "未注册");

    /** 入库取值。 */
    private final String code;
    /** 页面展示名称。 */
    private final String label;

    ScheduledTaskLogResult(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }

    /** 按编码返回展示名称,未知编码原样返回。 */
    public static String labelOf(String code) {
        for (ScheduledTaskLogResult result : values()) {
            if (result.code.equals(code)) return result.label;
        }
        return code;
    }
}
