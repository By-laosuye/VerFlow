package com.laosuye.verflow.modules.release.enums;

/**
 * 发布任务类型,用于区分常规发布与回滚发布。
 * 回滚不另建执行链路,只是把某个历史版本重新部署一次,因此仅在申请记录上做标识。
 *
 * @author laosuye
 */
public enum ReleaseTaskType {

    /** 常规发布。 */
    DEPLOY("DEPLOY", "发布"),
    /** 回滚发布,内容版本沿用被回滚的历史版本。 */
    ROLLBACK("ROLLBACK", "回滚");

    /** 数据库与接口使用的类型编码。 */
    private final String code;
    /** 页面展示名称。 */
    private final String label;

    ReleaseTaskType(String code, String label) {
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

    /** 按编码返回展示名称,未知编码按常规发布处理,兼容历史数据。 */
    public static String labelOf(String code) {
        for (ReleaseTaskType type : values()) {
            if (type.code.equals(code)) return type.label;
        }
        return DEPLOY.label;
    }
}
