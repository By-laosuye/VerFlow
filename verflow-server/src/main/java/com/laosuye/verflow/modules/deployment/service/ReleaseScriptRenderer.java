package com.laosuye.verflow.modules.deployment.service;

import com.laosuye.verflow.modules.deployment.dto.DeploymentScriptConfig;
import com.laosuye.verflow.modules.deployment.dto.DeploymentScriptPreviewResponse;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Service;

/**
 * 发布脚本渲染服务。
 * 每个应用只生成一个 start.sh，语义固定为「先停止旧进程，再启动新进程」：
 * 停止逻辑收敛成 stop_app / stop_container 函数，在启动前调用一次，因此不需要单独的 stop.sh。
 * 覆盖制品与停止旧进程的先后顺序由部署链路保证（同目录 cp + mv，旧进程持有旧 inode），
 * 脚本本身不承担「预停」职责，也不接受任何命令行参数。
 * 只按固定模板与已校验参数拼装，不接受任何自由脚本文本，
 * 因此不会把用户输入直接变为可执行命令；所有路径与参数在调用前必须完成白名单校验。
 * 进程匹配统一以命令行中的制品绝对路径或 catalina.home 为准，不依赖 PID 文件。
 *
 * @author laosuye
 */
@Service
public class ReleaseScriptRenderer {

    /** JAR 形态：独立 Java 进程，平台直接启动并采集日志。 */
    public static final String FLAVOR_JAVA_PROCESS = "JAVA_PROCESS";
    /** WAR 形态：重启外部 Tomcat 容器，war 已由平台覆盖到容器部署目录。 */
    public static final String FLAVOR_TOMCAT_CONTAINER = "TOMCAT_CONTAINER";
    /** 容器默认启动脚本，相对容器根目录。 */
    private static final String DEFAULT_STARTUP_SCRIPT = "bin/startup.sh";
    /** 容器默认停止脚本，相对容器根目录。 */
    private static final String DEFAULT_SHUTDOWN_SCRIPT = "bin/shutdown.sh";
    /** 停止等待秒数上限，与页面输入范围保持一致。 */
    private static final int MAX_STOP_WAIT_SECONDS = 120;
    /** 停止等待秒数默认值。 */
    private static final int DEFAULT_STOP_WAIT_SECONDS = 20;
    /** 脚本头注释时间格式。 */
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /**
     * Java 可执行文件定位顺序：显式传入的 JAVA_BIN 优先，其次是 JAVA_HOME/bin/java，最后回退 PATH 中的 java。
     * 页面只维护 JDK 根目录，脚本自行推导可执行文件路径，避免用户把目录和文件路径混填。
     */
    private static final String JAVA_BIN_BLOCK = "JAVA_BIN=\"${JAVA_BIN:-}\"\n"
            + "if [ -z \"$JAVA_BIN\" ]; then\n"
            + "    if [ -n \"${JAVA_HOME:-}\" ]; then\n"
            + "        JAVA_BIN=\"$JAVA_HOME/bin/java\"\n"
            + "    else\n"
            + "        JAVA_BIN=java\n"
            + "    fi\n"
            + "fi\n";

    /**
     * 按应用类型渲染启动脚本。
     *
     * @param applicationType 应用类型：JAR 或 WAR
     * @param applicationName 应用名称，写入脚本头注释便于运维识别
     * @param deployPath 部署目录绝对路径，JAR 脚本的工作目录与制品所在目录
     * @param logPath 服务日志绝对路径，写进脚本由脚本自己重定向；为空表示不重定向
     * @param config 已校验的脚本参数
     * @return 渲染后的脚本
     */
    public DeploymentScriptPreviewResponse render(String applicationType, String applicationName, String deployPath,
            String logPath, DeploymentScriptConfig config) {
        if (config == null) throw new IllegalArgumentException("脚本参数缺失，无法生成启动脚本");
        if ("WAR".equalsIgnoreCase(applicationType)) {
            return renderContainer(applicationName, logPath, config);
        }
        return renderJavaProcess(applicationName, deployPath, logPath, config);
    }

    /**
     * 判断应用类型对应的脚本形态，页面与后端校验共用同一套判定。
     *
     * @param applicationType 应用类型
     * @return 脚本形态
     */
    public String flavorOf(String applicationType) {
        return "WAR".equalsIgnoreCase(applicationType) ? FLAVOR_TOMCAT_CONTAINER : FLAVOR_JAVA_PROCESS;
    }

    /** 渲染独立 Java 进程形态的启动脚本。 */
    private DeploymentScriptPreviewResponse renderJavaProcess(String applicationName, String deployPath, String logPath,
            DeploymentScriptConfig config) {
        String jvmArgs = jvmArguments(config);
        String stopWait = String.valueOf(stopWaitSeconds(config));
        // 日志块为空时（应用自管或未配置日志路径），后台进程必须自行断开输出管道，
        // 否则 Java 进程会一直持有 SSH 通道的 stdout/stderr，导致平台执行脚本无法结束
        String logBlock = logBlock(applicationName, logPath, config);
        String processOutput = logBlock.isEmpty() ? " >/dev/null 2>&1" : "";
        // 制品名可能由平台以环境变量注入为相对名，统一补成绝对路径后再用于进程匹配，
        // 避免同一台机器上不同目录的同名 JAR 被误杀
        String appJarBlock = "APP_JAR=\"${APP_JAR:-}\"\n"
                + "if [ -z \"$APP_JAR\" ]; then\n"
                + "    APP_JAR=$(ls -t \"$APP_HOME\"/*.jar 2>/dev/null | head -n 1)\n"
                + "fi\n"
                + "case \"$APP_JAR\" in\n"
                + "    /*) ;;\n"
                + "    *) APP_JAR=\"$APP_HOME/${APP_JAR:-}\" ;;\n"
                + "esac\n";

        StringBuilder script = new StringBuilder();
        script.append("#!/bin/sh\n");
        script.append(header(applicationName));
        script.append("set -u\n\n");
        script.append(logBlock);
        script.append("APP_HOME='").append(deployPath).append("'\n");
        script.append(javaHomeExport(config));
        script.append(JAVA_BIN_BLOCK);
        script.append("JVM_OPTS='").append(jvmArgs).append("'\n");
        script.append(appJarBlock);
        script.append("\n# 停止旧进程：按制品绝对路径匹配命令行，不依赖 PID 文件\n");
        script.append("stop_app() {\n");
        script.append("    PIDS=$(pgrep -f \"$APP_JAR\" 2>/dev/null || true)\n");
        script.append("    if [ -z \"$PIDS\" ]; then\n");
        script.append("        echo \"[verflow] 未找到运行中的进程，视为未运行\"\n");
        script.append("        return 0\n");
        script.append("    fi\n");
        script.append("    echo \"[verflow] 停止进程 $PIDS\"\n");
        script.append("    kill $PIDS 2>/dev/null || true\n");
        script.append("    i=0\n");
        script.append("    while [ \"$i\" -lt ").append(stopWait)
                .append(" ] && pgrep -f \"$APP_JAR\" >/dev/null 2>&1; do\n");
        script.append("        sleep 1\n");
        script.append("        i=$((i + 1))\n");
        script.append("    done\n");
        script.append("    PIDS=$(pgrep -f \"$APP_JAR\" 2>/dev/null || true)\n");
        script.append("    if [ -n \"$PIDS\" ]; then\n");
        script.append("        echo \"[verflow] 进程未在 ").append(stopWait).append(" 秒内退出，强制结束 $PIDS\"\n");
        script.append("        kill -9 $PIDS 2>/dev/null || true\n");
        script.append("    fi\n");
        script.append("    return 0\n");
        script.append("}\n\n");
        script.append("command -v \"$JAVA_BIN\" >/dev/null 2>&1 || { echo \"[verflow] 未找到可执行的 java：$JAVA_BIN\" >&2; exit 1; }\n");
        script.append("[ -f \"$APP_JAR\" ] || { echo \"[verflow] 部署目录下未找到可启动的 JAR：$APP_JAR\" >&2; exit 1; }\n");
        script.append("cd \"$APP_HOME\" || { echo \"[verflow] 部署目录不存在：$APP_HOME\" >&2; exit 1; }\n\n");
        script.append("# 先停止旧进程，再启动新进程\n");
        script.append("stop_app\n\n");
        script.append("echo \"[verflow] 启动 $APP_JAR\"\n");
        script.append("nohup \"$JAVA_BIN\" $JVM_OPTS -jar \"$APP_JAR\"").append(processOutput).append(" &\n");
        script.append("sleep 2\n");
        script.append("NEW_PIDS=$(pgrep -f \"$APP_JAR\" 2>/dev/null || true)\n");
        script.append("if [ -n \"$NEW_PIDS\" ]; then\n");
        script.append("    echo \"[verflow] 启动完成，PID $NEW_PIDS\"\n");
        script.append("    exit 0\n");
        script.append("fi\n");
        script.append("echo \"[verflow] 进程启动后立即退出，请检查 JVM 参数、端口占用与配置\" >&2\n");
        script.append("exit 1\n");
        return new DeploymentScriptPreviewResponse(FLAVOR_JAVA_PROCESS, script.toString());
    }

    /** 渲染外部 Tomcat 容器形态的启动脚本。 */
    private DeploymentScriptPreviewResponse renderContainer(String applicationName, String logPath,
            DeploymentScriptConfig config) {
        String catalinaHome = blankToDefault(config.catalinaHome(), "");
        if (catalinaHome.isEmpty()) throw new IllegalArgumentException("使用外部容器时必须填写容器根目录");
        String startupScript = blankToDefault(config.startupScript(), DEFAULT_STARTUP_SCRIPT);
        String shutdownScript = blankToDefault(config.shutdownScript(), DEFAULT_SHUTDOWN_SCRIPT);
        String stopWait = String.valueOf(stopWaitSeconds(config));
        String jvmArgs = jvmArguments(config);
        // 容器进程的命令行固定带 -Dcatalina.home=<容器根目录>，用它匹配进程即可，无需容器 PID 文件
        String processPattern = "catalina.home=" + catalinaHome;

        StringBuilder script = new StringBuilder();
        script.append("#!/bin/sh\n");
        script.append(header(applicationName));
        script.append("set -u\n\n");
        script.append(logBlock(applicationName, logPath, config));
        script.append("CATALINA_HOME='").append(catalinaHome).append("'\n");
        script.append("STARTUP_BIN=\"$CATALINA_HOME/").append(startupScript).append("\"\n");
        script.append("SHUTDOWN_BIN=\"$CATALINA_HOME/").append(shutdownScript).append("\"\n");
        script.append("export CATALINA_HOME\n");
        script.append(javaHomeExport(config));
        // startup.sh 不接受命令行 JVM 参数，只能通过 JAVA_OPTS 交给 catalina.sh，因此在此导出；
        // 原值非空时追加而非覆盖，避免冲掉容器自身已有的调优参数
        if (!jvmArgs.isEmpty()) {
            script.append("if [ -n \"${JAVA_OPTS:-}\" ]; then\n");
            script.append("    export JAVA_OPTS=\"$JAVA_OPTS ").append(jvmArgs).append("\"\n");
            script.append("else\n");
            script.append("    export JAVA_OPTS=\"").append(jvmArgs).append("\"\n");
            script.append("fi\n");
        }
        script.append("\n# 停止容器：按 catalina.home 匹配进程，不依赖容器 PID 文件\n");
        script.append("stop_container() {\n");
        script.append("    PIDS=$(pgrep -f \"").append(processPattern).append("\" 2>/dev/null || true)\n");
        script.append("    if [ -z \"$PIDS\" ]; then\n");
        script.append("        echo \"[verflow] 未找到容器进程，视为未运行\"\n");
        script.append("        return 0\n");
        script.append("    fi\n");
        script.append("    echo \"[verflow] 停止容器，PID $PIDS\"\n");
        script.append("    \"$SHUTDOWN_BIN\" >/dev/null 2>&1 || true\n");
        script.append("    i=0\n");
        script.append("    while [ \"$i\" -lt ").append(stopWait).append(" ] && pgrep -f \"").append(processPattern)
                .append("\" >/dev/null 2>&1; do\n");
        script.append("        sleep 1\n");
        script.append("        i=$((i + 1))\n");
        script.append("    done\n");
        script.append("    PIDS=$(pgrep -f \"").append(processPattern).append("\" 2>/dev/null || true)\n");
        script.append("    if [ -n \"$PIDS\" ]; then\n");
        script.append("        echo \"[verflow] 容器未在 ").append(stopWait).append(" 秒内退出，强制结束 $PIDS\"\n");
        script.append("        kill -9 $PIDS 2>/dev/null || true\n");
        script.append("    fi\n");
        script.append("    return 0\n");
        script.append("}\n\n");
        script.append("if [ ! -x \"$STARTUP_BIN\" ]; then\n");
        script.append("    echo \"[verflow] 容器启动脚本不存在或不可执行：$STARTUP_BIN\" >&2\n");
        script.append("    exit 1\n");
        script.append("fi\n\n");
        script.append("# 先停止容器，再启动容器\n");
        script.append("stop_container\n\n");
        script.append("echo \"[verflow] 启动容器 $CATALINA_HOME\"\n");
        script.append("\"$STARTUP_BIN\" || { echo \"[verflow] 容器启动失败\" >&2; exit 1; }\n");
        script.append("sleep 2\n");
        script.append("if pgrep -f \"").append(processPattern).append("\" >/dev/null 2>&1; then\n");
        script.append("    echo \"[verflow] 容器已启动\"\n");
        script.append("    exit 0\n");
        script.append("fi\n");
        script.append("echo \"[verflow] 容器未出现，请在容器日志中确认启动结果\"\n");
        script.append("exit 0\n");
        return new DeploymentScriptPreviewResponse(FLAVOR_TOMCAT_CONTAINER, script.toString());
    }

    /**
     * 取受控 JVM 参数串。
     * 所有启动参数（包括 Profile、服务端口）都由这一处承载，不按字段自动追加，
     * 避免同一个参数既能写在参数表里、又能由某个开关隐式生成，出现两处真相。
     */
    private String jvmArguments(DeploymentScriptConfig config) {
        return config.jvmOpts() == null ? "" : config.jvmOpts().trim();
    }

    /** 填写了 JDK 根目录时导出 JAVA_HOME，供脚本推导 java 可执行文件与容器启动使用。 */
    private String javaHomeExport(DeploymentScriptConfig config) {
        return config.javaHome() == null || config.javaHome().isBlank() ? ""
                : "export JAVA_HOME='" + config.javaHome().trim() + "'\n";
    }

    /**
     * 日志块：仅「平台托管」模式下由脚本把输出重定向到发布配置的日志路径。
     * 平台执行脚本时不再指定日志，只负责把脚本丢到后台，
     * 因此手工在主机上直接执行脚本与平台执行的行为完全一致。
     * 「应用自管」模式下返回空串：应用自己（如 logback）写日志文件，脚本不接管输出，避免两个写者争抢同一文件。
     * 代价是日志路径写进了脚本，改路径要重新生成脚本（页面可编辑脚本兜底）。
     *
     * @param applicationName 应用名称，写入每次执行的分隔标记
     * @param logPath 服务日志绝对路径，为空时不重定向
     * @param config 脚本参数，其中的日志方式决定是否生成重定向
     * @return 脚本片段，应用自管或未配置日志路径时为空串
     */
    private String logBlock(String applicationName, String logPath, DeploymentScriptConfig config) {
        if (!isPlatformLogMode(config) || logPath == null || logPath.isBlank()) return "";
        String app = blankToDefault(applicationName, "-");
        return "# 服务日志：由脚本自己重定向，平台执行时不再指定日志；手工执行时终端无输出，用 tail -f 查看\n"
                // 路径写死在脚本里:执行链路上不再有第二个地方指定日志,排查时只看脚本即可
                + "LOG_FILE='" + logPath.trim() + "'\n"
                + "LOG_DIR=$(dirname \"$LOG_FILE\")\n"
                + "mkdir -p \"$LOG_DIR\" 2>/dev/null || true\n"
                // 用子 shell 里的 `: >>` 试探可写性:直接把重定向写在 exec 或特殊内建命令上，
                // 失败会立即终止 shell（POSIX 语义），连提示都来不及打印
                + "if ! ( : >> \"$LOG_FILE\" ) 2>/dev/null; then\n"
                + "    echo \"[verflow] 日志文件不可写，请检查目录权限：$LOG_FILE\" >&2\n"
                + "    exit 1\n"
                + "fi\n"
                + "exec >> \"$LOG_FILE\" 2>&1\n"
                + "\n"
                + "echo \"\"\n"
                + "echo \"[verflow] ======== $(date '+%Y-%m-%d %H:%M:%S') 应用：" + app + " 开始执行 ========\"\n"
                + "\n";
    }

    /**
     * 是否由平台脚本接管日志输出。
     * 历史配置没有日志方式字段时按平台托管处理，保证旧配置行为不变。
     */
    private boolean isPlatformLogMode(DeploymentScriptConfig config) {
        String mode = config.logMode();
        return mode == null || mode.isBlank() || DeploymentScriptConfig.LOG_MODE_PLATFORM.equals(mode.trim());
    }

    /** 统一脚本头注释，标明来源、用途与生成时间，避免运维误以为可手工维护。 */
    private String header(String applicationName) {
        return "# 由 VerFlow 发布平台生成｜应用：" + blankToDefault(applicationName, "-")
                + "｜生成时间：" + LocalDateTime.now().format(TIMESTAMP) + "\n"
                + "# 每次发布会覆盖本文件，请勿在此文件内手工修改。\n"
                + "# 执行方式：先停止旧进程，再启动新进程。\n"
                + "# 日志：按发布配置选择由脚本重定向输出，或由应用自身写入日志文件。\n";
    }

    /** 停止等待秒数，缺省 20 秒，并收敛到合法区间。 */
    private int stopWaitSeconds(DeploymentScriptConfig config) {
        Integer configured = config.stopWaitSeconds();
        if (configured == null) return DEFAULT_STOP_WAIT_SECONDS;
        return Math.min(Math.max(configured, 1), MAX_STOP_WAIT_SECONDS);
    }

    /** 空字符串回退默认值。 */
    private String blankToDefault(String value, String defaultValue) {
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }
}
