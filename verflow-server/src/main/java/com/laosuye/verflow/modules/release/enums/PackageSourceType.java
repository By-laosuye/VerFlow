package com.laosuye.verflow.modules.release.enums;

/**
 * 发布包来源类型,决定新增发布申请时如何解析并固化发布包快照。
 *
 * @author laosuye
 */
public enum PackageSourceType {

    /** 上传新包,由受控上传接口保存到服务器本地磁盘。 */
    UPLOAD("UPLOAD", "上传新包"),
    /** 打包产物,复用构建任务成功归档的制品。 */
    BUILD_ARTIFACT("BUILD_ARTIFACT", "打包产物"),
    /** 历史包,复用同一应用与环境历史发布申请使用过的发布包。 */
    HISTORY("HISTORY", "历史包"),
    /** 在线打包,保存构建配置与分支快照;执行时先创建构建任务,成功后绑定制品再部署。 */
    ONLINE_BUILD("ONLINE_BUILD", "在线打包");

    /** 接口与数据库使用的来源编码。 */
    private final String code;
    /** 页面展示的来源名称。 */
    private final String label;

    PackageSourceType(String code, String label) {
        this.code = code;
        this.label = label;
    }

    /** 获取来源编码。 */
    public String getCode() {
        return code;
    }

    /** 获取页面展示的来源名称。 */
    public String getLabel() {
        return label;
    }

    /**
     * 按来源编码解析枚举,非法编码直接拒绝,避免绕过来源校验写入其他包快照。
     *
     * @param code 发布包来源编码
     * @return 发布包来源枚举
     */
    public static PackageSourceType fromCode(String code) {
        for (PackageSourceType type : values()) {
            if (type.code.equals(code)) return type;
        }
        throw new IllegalArgumentException("发布包来源类型不合法");
    }

    /** 按来源编码返回页面展示名称,未知编码原样返回。 */
    public static String labelOf(String code) {
        for (PackageSourceType type : values()) {
            if (type.code.equals(code)) return type.label;
        }
        return code;
    }
}