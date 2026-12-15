package com.laosuye.verflow.modules.release.enums;

/**
 * 单台目标主机的受控发布步骤。
 * ZIP 静态资源只执行检查、备份、上传、替换四步,停止服务、启动服务与健康检查标记为跳过;
 * JAR/WAR 服务制品按全部步骤执行。所有远端命令均由后端按步骤模板和已校验参数生成。
 *
 * @author laosuye
 */
public enum ReleaseHostStep {

    /** 主机执行前检查:验证部署目录、上传目录与必要命令可用。 */
    HOST_PRECHECK("HOST_PRECHECK", "主机执行前检查"),
    /** 备份当前版本:在受控备份目录保留上一版本文件或资源目录。 */
    BACKUP("BACKUP", "备份当前版本"),
    /** 上传发布包:通过 SSH 通道写入受控上传目录并校验 SHA-256。 */
    UPLOAD("UPLOAD", "上传发布包"),
    /** 写入部署脚本:平台生成模式下覆盖脚本目录中的 start.sh(内含先停后启),手工维护模式跳过。 */
    WRITE_SCRIPT("WRITE_SCRIPT", "写入部署脚本"),
    /** 停止服务:仅手工维护模式执行脚本目录下的 stop.sh;平台生成模式已并入启动脚本,本步骤跳过。 */
    STOP_SERVICE("STOP_SERVICE", "停止服务"),
    /** 替换发布内容:ZIP 解压后替换资源目录,JAR/WAR 覆盖部署目录中的制品。 */
    REPLACE_PACKAGE("REPLACE_PACKAGE", "替换发布内容"),
    /** 启动服务:后台执行发布配置指定的启动脚本。 */
    START_SERVICE("START_SERVICE", "启动服务"),
    /** 健康检查:按发布配置的协议、端口、路径和重试策略探测服务状态。 */
    HEALTH_CHECK("HEALTH_CHECK", "健康检查");

    /** 写入 release_application_host.current_step 的步骤编码。 */
    private final String code;
    /** 页面与日志展示的步骤名称。 */
    private final String stepName;

    ReleaseHostStep(String code, String stepName) {
        this.code = code;
        this.stepName = stepName;
    }

    /** 获取步骤编码。 */
    public String getCode() {
        return code;
    }

    /** 获取步骤名称。 */
    public String getStepName() {
        return stepName;
    }

    /**
     * 按步骤编码查询展示名称,未知编码原样返回。
     *
     * @param code 步骤编码
     * @return 步骤名称
     */
    public static String nameOf(String code) {
        for (ReleaseHostStep step : values()) {
            if (step.code.equals(code)) return step.stepName;
        }
        return code;
    }
}
