package com.laosuye.verflow.modules.release.enums;

import java.util.List;

/**
 * 发布执行全局步骤,枚举声明顺序即页面步骤条的展示顺序。
 * 步骤编码写入 release_application.current_step,前端与日志只做展示映射,
 * 执行阶段按本枚举顺序推进,不允许跳步。
 * 步骤按“准备 → 备份 → 上传 → 停服 → 替换 → 启动 → 校验”细分,
 * 主机阶段由 {@link ReleaseStepTracker} 按全部主机的进入情况聚合推进。
 *
 * @author laosuye
 */
public enum ReleaseStep {

    /** 发布前检查:校验配置快照、目标主机、凭证可解密与发布包可用性。 */
    PRECHECK("PRECHECK", "发布前检查"),
    /** 拉取代码:在线打包来源创建构建任务并把分支代码检出到全局构建临时目录。 */
    GIT_CHECKOUT("GIT_CHECKOUT", "拉取代码"),
    /** 打包构建:执行构建配置中的 Maven/NPM 命令并归档制品。 */
    BUILD_PACKAGE("BUILD_PACKAGE", "打包构建"),
    /** 执行数据库脚本:发布前执行发布配置关联库的未同步脚本，失败不阻断主机部署。 */
    DB_MIGRATION("DB_MIGRATION", "执行数据库脚本"),
    /** 目标主机检查:创建远端目录、校验部署根目录、必要命令与磁盘空间。 */
    HOST_PREPARE("HOST_PREPARE", "目标主机检查"),
    /** 备份当前版本:在目标主机的受控备份目录保留上一版本文件。 */
    BACKUP("BACKUP", "备份当前版本"),
    /** 上传发布包:通过 SSH 通道流式上传并按 SHA-256 与文件大小校验。 */
    UPLOAD_PACKAGE("UPLOAD_PACKAGE", "上传发布包"),
    /** 写入部署脚本:平台生成脚本模式下覆盖脚本目录中的 start.sh(内含先停后启),手工维护模式不展示该步骤。 */
    WRITE_SCRIPT("WRITE_SCRIPT", "写入部署脚本"),
    /** 停止服务:仅手工维护模式执行 stop.sh;平台生成模式已并入启动脚本,该步骤展示为跳过。 */
    STOP_SERVICE("STOP_SERVICE", "停止服务"),
    /** 解压并替换文件:ZIP 解压替换资源目录,JAR/WAR 覆盖部署目录制品。 */
    REPLACE_PACKAGE("REPLACE_PACKAGE", "解压并替换文件"),
    /** 启动服务:后台执行发布配置指定的启动脚本。 */
    START_SERVICE("START_SERVICE", "启动服务"),
    /** 启动校验:按配置的协议、端口、路径与重试策略探测服务状态。 */
    HEALTH_CHECK("HEALTH_CHECK", "启动校验"),
    /** 结果汇总:写入执行终态、结束时间、耗时与脱敏失败原因。 */
    FINISH("FINISH", "结果汇总");

    /** 写入数据库和接口响应的步骤编码。 */
    private final String code;
    /** 页面与日志展示的步骤名称。 */
    private final String stepName;

    ReleaseStep(String code, String stepName) {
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
     * 主机阶段步骤,按实际执行顺序排列,用于聚合全部主机的进入情况。
     * 主机执行前检查归入发布前检查,便于页面统一展示。
     *
     * @return 主机阶段全局步骤
     */
    public static List<ReleaseStep> hostSteps() {
        return List.of(HOST_PREPARE, BACKUP, UPLOAD_PACKAGE, WRITE_SCRIPT, STOP_SERVICE, REPLACE_PACKAGE,
                START_SERVICE, HEALTH_CHECK);
    }

    /**
     * 将单台主机步骤映射为全局步骤,未识别的编码返回 null。
     *
     * @param hostStep 主机步骤
     * @return 对应的全局步骤
     */
    public static ReleaseStep fromHostStep(ReleaseHostStep hostStep) {
        if (hostStep == null) return null;
        return switch (hostStep) {
            case HOST_PRECHECK -> HOST_PREPARE;
            case BACKUP -> BACKUP;
            case UPLOAD -> UPLOAD_PACKAGE;
            case WRITE_SCRIPT -> WRITE_SCRIPT;
            case STOP_SERVICE -> STOP_SERVICE;
            case REPLACE_PACKAGE -> REPLACE_PACKAGE;
            case START_SERVICE -> START_SERVICE;
            case HEALTH_CHECK -> HEALTH_CHECK;
        };
    }

    /**
     * 按步骤编码查询展示名称,历史数据编码未知时原样返回,避免详情页展示空白。
     *
     * @param code 步骤编码
     * @return 步骤名称
     */
    public static String nameOf(String code) {
        for (ReleaseStep step : values()) {
            if (step.code.equals(code)) return step.stepName;
        }
        return code;
    }

    /**
     * 按步骤编码查询顺序下标,用于推导各步骤的展示状态。
     *
     * @param code 步骤编码
     * @return 顺序下标,编码为空或未知时返回 -1
     */
    public static int indexOf(String code) {
        if (code == null) return -1;
        for (ReleaseStep step : values()) {
            if (step.code.equals(code)) return step.ordinal();
        }
        return -1;
    }
}
