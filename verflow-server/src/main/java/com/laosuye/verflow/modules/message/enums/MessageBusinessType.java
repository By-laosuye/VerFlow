package com.laosuye.verflow.modules.message.enums;

/**
 * 消息业务对象类型。与消息主体的 business_type 字段一一对应，
 * 决定消息链接的渲染方式与业务页反查入口。
 *
 * @author laosuye
 */
public enum MessageBusinessType {

    /** 发布申请，链接定位到发布执行页。 */
    RELEASE_APPLICATION("发布申请"),
    /** 打包任务，链接定位到构建配置页的打包记录。 */
    BUILD_TASK("打包任务"),
    /** 数据库脚本执行记录。 */
    DB_SCRIPT("数据库脚本"),
    /** 定时任务,链接定位到定时任务列表。 */
    SCHEDULED_TASK("定时任务"),
    /** 平台自身事件,没有具体业务对象。 */
    SYSTEM("系统");

    /** 类型中文名称。 */
    private final String label;

    MessageBusinessType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
