package com.laosuye.verflow.modules.message.enums;

/**
 * 消息事件类型。首期只覆盖发布、打包、数据库脚本与重启收敛四类终态事件，
 * 步骤变化、日志追加、配置增删改一律不产生消息，避免消息中心退化成日志垃圾桶。
 *
 * @author laosuye
 */
public enum MessageType {

    /** 发布成功。 */
    RELEASE_SUCCESS("发布成功", MessageLevel.INFO, MessageBusinessType.RELEASE_APPLICATION, "release", false),
    /** 发布失败。 */
    RELEASE_FAILED("发布失败", MessageLevel.ERROR, MessageBusinessType.RELEASE_APPLICATION, "release", true),
    /** 发布超时。 */
    RELEASE_TIMEOUT("发布超时", MessageLevel.ERROR, MessageBusinessType.RELEASE_APPLICATION, "release", true),
    /** 发布被用户取消。 */
    RELEASE_CANCELLED("发布已取消", MessageLevel.INFO, MessageBusinessType.RELEASE_APPLICATION, "release", false),
    /** 打包成功。 */
    BUILD_SUCCESS("打包成功", MessageLevel.INFO, MessageBusinessType.BUILD_TASK, "build", false),
    /** 打包失败。 */
    BUILD_FAILED("打包失败", MessageLevel.ERROR, MessageBusinessType.BUILD_TASK, "build", true),
    /** 发布过程中的数据库脚本执行失败，不阻断主机部署但必须让人知道。 */
    DB_SCRIPT_FAILED("数据库脚本执行失败", MessageLevel.ERROR, MessageBusinessType.DB_SCRIPT, "db", true),
    /** 服务重启后残留任务被收敛为失败。 */
    TASK_RECOVERED("任务中断已收敛", MessageLevel.ERROR, MessageBusinessType.RELEASE_APPLICATION, "recover", true),
    /** 定时任务执行成功,通知创建人。 */
    SCHEDULE_SUCCESS("定时任务成功", MessageLevel.INFO, MessageBusinessType.SCHEDULED_TASK, "schedule", false),
    /** 定时任务可重试失败,通知创建人当前重试进度。 */
    SCHEDULE_RETRY("定时任务重试", MessageLevel.WARN, MessageBusinessType.SCHEDULED_TASK, "schedule", false),
    /** 定时任务执行失败,需通知创建人处理。 */
    SCHEDULE_FAILED("定时任务失败", MessageLevel.ERROR, MessageBusinessType.SCHEDULED_TASK, "schedule", true);

    /** 类型中文名称，列表与详情直接展示。 */
    private final String label;
    /** 消息等级。 */
    private final MessageLevel level;
    /** 对应业务对象类型。 */
    private final MessageBusinessType businessType;
    /** 幂等键前缀，与业务编号拼装成 dedup_key。 */
    private final String dedupPrefix;
    /** 是否属于失败类消息，失败类消息必须带跳转定位参数。 */
    private final boolean failure;

    MessageType(String label, MessageLevel level, MessageBusinessType businessType, String dedupPrefix,
            boolean failure) {
        this.label = label;
        this.level = level;
        this.businessType = businessType;
        this.dedupPrefix = dedupPrefix;
        this.failure = failure;
    }

    public String getLabel() {
        return label;
    }

    public MessageLevel getLevel() {
        return level;
    }

    public MessageBusinessType getBusinessType() {
        return businessType;
    }

    public String getDedupPrefix() {
        return dedupPrefix;
    }

    public boolean isFailure() {
        return failure;
    }

    /**
     * 按编码解析事件类型，未知编码返回 null。历史消息可能带有已下线的类型，
     * 展示层需要能够容忍这种情况而不是抛异常。
     *
     * @param code 事件类型编码
     * @return 事件类型，未知时返回 null
     */
    public static MessageType of(String code) {
        if (code == null) {
            return null;
        }
        for (MessageType type : values()) {
            if (type.name().equalsIgnoreCase(code)) {
                return type;
            }
        }
        return null;
    }

    /**
     * 解析事件类型中文名称，未知编码原样返回，避免页面出现空白。
     *
     * @param code 事件类型编码
     * @return 中文名称
     */
    public static String labelOf(String code) {
        MessageType type = of(code);
        return type == null ? (code == null ? "" : code) : type.getLabel();
    }
}
