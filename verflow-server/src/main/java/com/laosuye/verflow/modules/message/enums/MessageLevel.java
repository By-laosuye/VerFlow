package com.laosuye.verflow.modules.message.enums;

/**
 * 消息等级。等级决定页面图标与颜色，也是后续外部渠道路由的依据：
 * ERROR 走站内与外部渠道，INFO 只走站内。
 *
 * @author laosuye
 */
public enum MessageLevel {

    /** 提示类，例如发布成功、打包成功、发布已取消，只告知结果、不要求处理。 */
    INFO("提示"),
    /** 警告，用于不阻断流程但需要人工确认的结果。 */
    WARN("警告"),
    /** 错误，需要立即处理。 */
    ERROR("错误");

    /** 等级中文名称，供消息中心页面展示。 */
    private final String label;

    MessageLevel(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /**
     * 按编码解析等级，未知编码按 INFO 处理，避免历史数据导致页面报错。
     *
     * @param code 等级编码
     * @return 消息等级
     */
    public static MessageLevel of(String code) {
        if (code == null) {
            return INFO;
        }
        for (MessageLevel level : values()) {
            if (level.name().equalsIgnoreCase(code)) {
                return level;
            }
        }
        return INFO;
    }

    /**
     * 解析等级中文名称。
     *
     * @param code 等级编码
     * @return 中文名称
     */
    public static String labelOf(String code) {
        return of(code).getLabel();
    }
}
