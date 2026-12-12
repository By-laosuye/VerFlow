package com.laosuye.verflow.modules.scheduler.enums;

/**
 * 定时任务类型目录,仅用于页面下拉展示与文案回显,不参与运行时路由。
 * 运行时由各业务模块处理器通过 supports 声明类型编码,新增类型无需修改本枚举。
 *
 * @author laosuye
 */
public enum ScheduledTaskType {

    /** 定时发布,到点触发一条待执行发布申请。 */
    RELEASE_PUBLISH("RELEASE_PUBLISH", "定时发布"),
    /** 定时删除发布记录,到点删除一条或多条发布申请记录。 */
    RELEASE_DELETE("RELEASE_DELETE", "定时删除发布记录");

    /** 数据库与接口使用的类型编码。 */
    private final String code;
    /** 页面展示名称。 */
    private final String label;

    ScheduledTaskType(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 获取类型编码。 */
    public String getCode() {
        return code;
    }

    /** 获取页面展示名称。 */
    public String getLabel() {
        return label;
    }

    /** 按编码返回展示名称,未知编码原样返回,便于展示后续扩展的自定义类型。 */
    public static String labelOf(String code) {
        for (ScheduledTaskType type : values()) {
            if (type.code.equals(code)) return type.label;
        }
        return code;
    }
}
