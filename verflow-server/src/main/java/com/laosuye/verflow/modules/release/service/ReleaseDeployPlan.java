package com.laosuye.verflow.modules.release.service;

import com.laosuye.verflow.modules.release.dto.ReleaseConfigSnapshot;
import com.laosuye.verflow.modules.release.dto.ReleaseConfigVariableSnapshot;
import com.laosuye.verflow.modules.release.entity.ReleaseApplication;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 单次发布的受控部署计划,由发布申请保存的配置快照解析得到。
 * 所有远端目录、脚本名、健康检查参数在此统一校验与归一化,执行阶段只使用校验后的结果,
 * 不再接受前端传入的路径、命令或主机信息。
 *
 * @param executionNo 本次执行编号,用于执行日志与并发锁标识
 * @param versionNo 本次发布的版本号,用于远端备份目录、上传临时文件与解压目录命名
 * @param applicationType 应用类型:ZIP、JAR、WAR
 * @param root 受控部署根目录:ZIP 为部署根目录,JAR/WAR 为服务根目录
 * @param targetPath 发布内容落点:ZIP 为资源目录,JAR/WAR 为部署目录
 * @param uploadPath 远端上传目录,发布包先写入此处再校验
 * @param backupPath 本次执行的受控备份目录
 * @param scriptPath 受控脚本目录
 * @param startScript 启动脚本文件名,为空时不执行启动步骤
 * @param logFilePath 启动脚本输出追加的日志文件,为空时丢弃输出
 * @param healthProtocol 健康检查协议,为空表示未启用健康检查
 * @param healthPort 健康检查端口
 * @param healthPath 健康检查请求路径
 * @param healthMethod 健康检查请求方法
 * @param expectedStatusCodes 健康检查可接受的 HTTP 状态码
 * @param healthTimeoutSeconds 单次健康检查超时秒数
 * @param retryIntervalSeconds 健康检查重试间隔秒数
 * @param retryCount 健康检查重试次数
 * @param startupWaitSeconds 启动后采集服务日志的最长等待秒数,等待结束后再执行健康检查
 * @param maxParallelism 主机发布最大并发数,串行模式固定为 1
 * @param backupEnabled 是否需要备份,关闭时发布前清理历史备份与临时目录
 * @param scriptMode 启动脚本维护方式:0-手工维护,1-平台生成并在本步骤写入目标主机
 * @param startScriptContent 平台生成的启动脚本内容,手工维护模式下为空
 * @param stopScriptContent 已废弃:平台脚本改为单文件(先停后启)，新申请恒为空，仅为兼容历史快照保留
 * @param artifactName 固定部署制品名,为空时使用本次实际发布包文件名
 * @author laosuye
 */
public record ReleaseDeployPlan(String executionNo, String versionNo, String applicationType, String root,
        String targetPath, String uploadPath, String backupPath, String scriptPath, String startScript,
        String logFilePath, String healthProtocol, int healthPort, String healthPath,
        String healthMethod, Set<Integer> expectedStatusCodes, int healthTimeoutSeconds, int retryIntervalSeconds,
        int retryCount, int startupWaitSeconds, int maxParallelism, boolean backupEnabled, Integer scriptMode, String startScriptContent,
        String stopScriptContent, String artifactName) {

    /** 远端绝对路径白名单,只允许字母、数字、点、下划线、短横线与斜杠。 */
    private static final Pattern SAFE_ABSOLUTE_PATH = Pattern.compile("^/(?:[A-Za-z0-9._-]+/?)*$");
    /** 远端相对路径白名单,拒绝以斜杠开头。 */
    private static final Pattern SAFE_RELATIVE_PATH = Pattern.compile("^(?:[A-Za-z0-9._-]+/?)*$");
    /** 受控脚本文件名白名单。 */
    private static final Pattern SAFE_SCRIPT_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$");
    /** 健康检查请求路径白名单,禁止换行、引号与 Shell 控制字符。 */
    private static final Pattern SAFE_HEALTH_PATH = Pattern.compile("^/(?:[A-Za-z0-9._~/%=?&-]*)$");
    /** 受控备份目录名,备份目录固定位于部署根目录下。 */
    private static final String BACKUP_DIRECTORY_NAME = ".verflow-backup";
    /** 备份目录名允许的字符集合,用于把版本号归一化为安全的目录名。 */
    private static final Pattern SAFE_BACKUP_NAME = Pattern.compile("[^A-Za-z0-9._-]");
    /** 备份目录名最大长度,过长的版本号会被截断。 */
    private static final int BACKUP_NAME_MAX_LENGTH = 64;
    /** 并行发布的最大并发上限,避免单次发布同时操作过多主机。 */
    private static final int MAX_PARALLELISM_LIMIT = 8;

    /** ZIP 静态资源类型。 */
    private static final String ZIP_TYPE = "ZIP";

    /** 服务日志默认相对路径,与配置页的默认值保持一致。 */
    private static final String DEFAULT_LOG_PATH = "logs/application.log";

    /**
     * 解析服务日志的绝对路径。
     * 配置页渲染脚本与执行阶段构建部署计划共用这一套规则,
     * 保证页面上看到的日志路径与写进脚本的完全一致。
     *
     * @param serviceRoot 服务根目录绝对路径
     * @param rawLogPath 配置里的日志路径,可为绝对路径,留空使用默认值
     * @return 归一化后的绝对路径;服务根目录为空时返回 null
     */
    public static String resolveLogPath(String serviceRoot, String rawLogPath) {
        String root = trimToEmpty(serviceRoot);
        if (root.isEmpty()) return null;
        String value = trimToEmpty(rawLogPath).isEmpty() ? DEFAULT_LOG_PATH : rawLogPath.trim();
        return resolveOptionalFile(root, value);
    }

    /**
     * 判断是否为 ZIP 静态资源发布。
     *
     * @return ZIP 类型返回 true
     */
    public boolean zipPackage() {
        return ZIP_TYPE.equals(applicationType);
    }

    /**
     * 发布包在目标主机上的临时存放路径。
     * 文件名使用发布版本号(如 20261214.V2.zip),与备份目录命名保持一致,运维登录主机后可直接按版本辨识;
     * 版本号缺失时 versionNo 已回退为执行编号,此处不再单独兜底。
     *
     * @return 远端临时文件绝对路径
     */
    public String remotePackagePath() {
        return uploadPath + "/" + versionNo + "." + applicationType.toLowerCase(Locale.ROOT);
    }

    /**
     * ZIP 发布包解压目录,固定位于上传目录下,目录名同样使用发布版本号(unpack-{版本号})。
     * 解压目录在替换前会被删除重建,因此同一版本重复发布时以最后一次为准,不再按执行编号隔离。
     *
     * @return 远端解压目录绝对路径
     */
    public String unpackPath() {
        return uploadPath + "/unpack-" + versionNo;
    }

    /**
     * 备份目录相对部署根目录的路径,写入 release_application_host.backup_path。
     * 目录名使用发布版本号,运维登录主机后可直接按版本辨识备份来源。
     *
     * @return 受控相对路径
     */
    public String relativeBackupPath() {
        return BACKUP_DIRECTORY_NAME + "/" + versionNo;
    }

    /**
     * 由发布申请与配置快照构建部署计划,任何参数缺失或格式非法都会立即抛出可读异常。
     *
     * @param application 发布申请
     * @param snapshot 发布配置快照
     * @return 已校验的部署计划
     */
    public static ReleaseDeployPlan from(ReleaseApplication application, ReleaseConfigSnapshot snapshot) {
        if (application == null || snapshot == null) throw new IllegalArgumentException("发布配置快照缺失,无法执行发布");
        String executionNo = application.getExecutionNo();
        if (executionNo == null || executionNo.isBlank()) throw new IllegalArgumentException("发布执行编号缺失,无法执行发布");
        // 备份目录、上传临时文件与解压目录统一按版本号命名,版本号缺失或不可用时回退到执行编号,保证名字始终可用
        String backupName = safeBackupName(application, executionNo);
        String applicationType = application.getApplicationType();
        if (applicationType == null || applicationType.isBlank()) {
            applicationType = snapshot.applicationType();
        }
        Map<String, String> variables = flattenVariables(snapshot.variables());
        boolean zip = ZIP_TYPE.equals(applicationType);
        String root = normalizeAbsolute(zip ? variables.get("deployRoot") : variables.get("serviceRoot"), "部署根目录");
        String targetPath;
        String uploadPath;
        String scriptPath;
        String startScript = null;
        String logFilePath = null;
        if (zip) {
            targetPath = resolve(root, requireVariable(variables, "resourceDirectory", "资源目录"), "资源目录");
            if (targetPath.equals(root)) throw new IllegalArgumentException("ZIP 发布的资源目录不能与部署根目录相同");
            uploadPath = resolve(root, requireVariable(variables, "uploadTempDirectory", "临时上传目录"), "临时上传目录");
            scriptPath = root;
        } else {
            targetPath = resolve(root, optional(variables, "deployDirectory", "."), "部署目录");
            uploadPath = resolve(root, optional(variables, "uploadDirectory", "."), "上传目录");
            scriptPath = resolve(root, optional(variables, "scriptDirectory", "."), "脚本目录");
            startScript = requireScriptName(optional(variables, "startScript", "start.sh"));
            // 与服务端配置默认值保持一致,保证启动输出一定落到可采集的日志文件
            logFilePath = resolveLogPath(root, variables.get("logPath"));
        }
        if (zip && (uploadPath.equals(targetPath) || uploadPath.startsWith(targetPath + "/"))) {
            throw new IllegalArgumentException("ZIP 发布的临时上传目录不能位于资源目录内");
        }
        String backupPath = resolve(root, BACKUP_DIRECTORY_NAME + "/" + backupName, "备份目录");
        String protocol = trimToEmpty(variables.get("healthProtocol")).toUpperCase(Locale.ROOT);
        // 固定部署制品名:填了就按固定名落盘,避免带版本号的包名把启动脚本指向旧包、或让 WAR 生成新的 context path
        String artifactName = normalizeArtifactName(variables.get("deployArtifactName"), applicationType);
        Integer scriptMode = snapshot.scriptMode();
        return new ReleaseDeployPlan(executionNo, backupName, applicationType, root, targetPath, uploadPath, backupPath,
                scriptPath, startScript, logFilePath,
                protocol, parsePort(variables.get("healthPort")),
                protocol.isEmpty() ? "/" : normalizeHealthPath(variables.get("healthPath")),
                trimToEmpty(variables.get("healthMethod")).isEmpty() ? "GET"
                        : variables.get("healthMethod").trim().toUpperCase(Locale.ROOT),
                parseStatusCodes(variables.get("expectedStatusCodes")),
                parseInt(variables.get("healthTimeoutSeconds"), 10, 1, 60, "健康检查超时时间"),
                parseInt(variables.get("retryIntervalSeconds"), 5, 1, 300, "健康检查重试间隔"),
                parseInt(variables.get("retryCount"), 30, 0, 60, "健康检查重试次数"),
                parseInt(variables.get("startupWaitSeconds"), 15, 3, 120, "启动日志等待时间"),
                resolveParallelism(snapshot),
                // 历史快照没有备份开关字段,按开启处理,保证在途和历史发布行为不变
                !Boolean.FALSE.equals(snapshot.backupEnabled()),
                scriptMode, snapshot.startScriptContent(),
                snapshot.stopScriptContent(), artifactName);
    }

    /**
     * 判断本次发布是否需要由平台写入启动脚本。
     * 仅平台生成模式且脚本内容非空时执行,手工维护模式保持原有行为。
     *
     * @return 需要写入脚本时返回 true
     */
    public boolean platformScript() {
        return scriptMode != null && scriptMode == 1 && startScriptContent != null && !startScriptContent.isBlank();
    }

    /**
     * 判断当前计划是否需要执行健康检查。
     *
     * @return 已配置健康检查协议时返回 true
     */
    public boolean healthCheckEnabled() {
        return !healthProtocol.isEmpty();
    }

    /** 将快照参数展开为键值表,忽略空白取值。 */
    private static Map<String, String> flattenVariables(List<ReleaseConfigVariableSnapshot> variables) {
        Map<String, String> values = new HashMap<>();
        if (variables == null) return values;
        for (ReleaseConfigVariableSnapshot variable : variables) {
            if (variable == null || variable.variableKey() == null) continue;
            values.put(variable.variableKey(), variable.plainValue() == null ? null : variable.plainValue().trim());
        }
        return values;
    }

    /** 读取必要参数,缺失时给出可读提示。 */
    private static String requireVariable(Map<String, String> variables, String key, String label) {
        String value = variables.get(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("发布配置缺少" + label + "参数");
        return value;
    }

    /** 读取可选参数,缺失时使用默认值。 */
    private static String optional(Map<String, String> variables, String key, String defaultValue) {
        String value = variables.get(key);
        return value == null || value.isBlank() ? defaultValue : value;
    }

    /** 校验并归一化绝对路径。 */
    private static String normalizeAbsolute(String value, String label) {
        String trimmed = trimToEmpty(value);
        if (trimmed.isEmpty()) throw new IllegalArgumentException("发布配置缺少" + label);
        if (!trimmed.startsWith("/") || !SAFE_ABSOLUTE_PATH.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("发布配置的" + label + "必须是以 / 开头的受控绝对路径");
        }
        return normalizeSegments(trimmed, label);
    }

    /** 校验并归一化相对路径,允许以点表示当前目录。 */
    private static String normalizeRelative(String value, String label) {
        String trimmed = trimToEmpty(value);
        if (trimmed.isEmpty() || ".".equals(trimmed)) return "";
        if (trimmed.startsWith("/") || !SAFE_RELATIVE_PATH.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("发布配置的" + label + "必须是相对路径");
        }
        return normalizeSegments(trimmed, label);
    }

    /** 将相对路径拼接到受控根目录,并拒绝跳出根目录。 */
    private static String resolve(String root, String relative, String label) {
        String normalizedRelative = normalizeRelative(relative, label);
        if (normalizedRelative.isEmpty()) return root;
        return "/".equals(root) ? "/" + normalizedRelative : root + "/" + normalizedRelative;
    }

    /**
     * 解析可选的日志文件路径,缺失时返回 null 表示丢弃脚本输出。
     * 允许绝对路径:WAR 容器模式下日志通常是容器安装目录下的 catalina.out,不在服务根目录内。
     */
    private static String resolveOptionalFile(String root, String relative) {
        String trimmed = trimToEmpty(relative);
        if (trimmed.startsWith("/")) return normalizeAbsolute(trimmed, "日志路径");
        String normalizedRelative = normalizeRelative(trimmed, "日志路径");
        if (normalizedRelative.isEmpty()) return null;
        return "/".equals(root) ? "/" + normalizedRelative : root + "/" + normalizedRelative;
    }

    /** 归一化路径片段,拒绝 .. 跳出受控目录。 */
    private static String normalizeSegments(String value, String label) {
        boolean absolute = value.startsWith("/");
        StringBuilder normalized = new StringBuilder();
        for (String segment : value.split("/")) {
            if (segment.isEmpty() || ".".equals(segment)) continue;
            if ("..".equals(segment)) throw new IllegalArgumentException("发布配置的" + label + "不允许包含上级目录");
            if (normalized.length() > 0) normalized.append('/');
            normalized.append(segment);
        }
        if (normalized.length() == 0) return absolute ? "/" : "";
        return absolute ? "/" + normalized : normalized.toString();
    }

    /** 校验受控脚本文件名,禁止携带路径、参数和 Shell 控制字符。 */
    private static String requireScriptName(String value) {
        String trimmed = trimToEmpty(value);
        if (trimmed.isEmpty()) return null;
        if (!SAFE_SCRIPT_NAME.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("发布配置的启动脚本名不合法");
        }
        return trimmed;
    }

    /**
     * 校验固定部署制品名,扩展名必须与应用类型一致。
     * 为空时返回 null,由执行阶段回退到本次实际发布包文件名。
     */
    private static String normalizeArtifactName(String value, String applicationType) {
        String trimmed = trimToEmpty(value);
        if (trimmed.isEmpty()) return null;
        if (!SAFE_SCRIPT_NAME.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("发布配置的部署制品名不合法");
        }
        String suffix = "." + trimToEmpty(applicationType).toLowerCase(Locale.ROOT);
        if (!trimmed.toLowerCase(Locale.ROOT).endsWith(suffix)) {
            throw new IllegalArgumentException("部署制品名的扩展名必须与应用类型一致:" + suffix);
        }
        return trimmed;
    }

    /** 校验健康检查请求路径,未配置时使用根路径。 */
    private static String normalizeHealthPath(String value) {
        String trimmed = trimToEmpty(value);
        if (trimmed.isEmpty()) return "/";
        if (!SAFE_HEALTH_PATH.matcher(trimmed).matches()) {
            throw new IllegalArgumentException("发布配置的健康检查路径不合法");
        }
        return trimmed;
    }

    /** 解析健康检查端口,缺失时使用 8080。 */
    private static int parsePort(String value) {
        return parseInt(value, 8080, 1, 65535, "健康检查端口");
    }

    /** 解析健康检查可接受状态码集合,缺失时使用 200。 */
    private static Set<Integer> parseStatusCodes(String value) {
        String trimmed = trimToEmpty(value);
        if (trimmed.isEmpty()) return Set.of(200);
        Set<Integer> codes = new LinkedHashSet<>();
        for (String item : trimmed.split(",")) {
            codes.add(parseInt(item, 0, 100, 599, "健康检查状态码"));
        }
        return codes;
    }

    /** 解析整数参数,格式非法或超出范围时抛出可读异常。 */
    private static int parseInt(String value, int defaultValue, int min, int max, String label) {
        String trimmed = trimToEmpty(value);
        if (trimmed.isEmpty()) return defaultValue;
        try {
            int parsed = Integer.parseInt(trimmed);
            if (parsed < min || parsed > max) throw new IllegalArgumentException(label + "超出允许范围");
            return parsed;
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(label + "格式不合法", exception);
        }
    }

    /** 按发布方式确定主机并发数,串行固定为 1,并行限制在受控上限内。 */
    private static int resolveParallelism(ReleaseConfigSnapshot snapshot) {
        if (!"PARALLEL".equals(snapshot.deploymentMode())) return 1;
        Integer configured = snapshot.maxParallelism();
        int value = configured == null ? 1 : configured;
        return Math.min(Math.max(value, 1), MAX_PARALLELISM_LIMIT);
    }

    /**
     * 生成远端备份目录名,优先使用发布版本号(如 20261130.V1),便于按版本直接辨识备份来源。
     * 版本号缺失、清洗后为空或仅由点号组成时回退为执行编号,保证目录名始终合法可用。
     */
    private static String safeBackupName(ReleaseApplication application, String executionNo) {
        String candidate = trimToEmpty(application.getVersionNo()).replaceAll("\\p{Cntrl}", "");
        if (candidate.isEmpty()) return executionNo;
        String name = SAFE_BACKUP_NAME.matcher(candidate).replaceAll("-");
        name = trimDots(name);
        if (name.length() > BACKUP_NAME_MAX_LENGTH) name = trimDots(name.substring(0, BACKUP_NAME_MAX_LENGTH));
        return name.isEmpty() ? executionNo : name;
    }

    /** 去掉目录名首尾的点号,避免生成 . / .. 之类的隐藏或不安全目录名。 */
    private static String trimDots(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && value.charAt(start) == '.') start++;
        while (end > start && value.charAt(end - 1) == '.') end--;
        return value.substring(start, end);
    }

    /**
     * 由发布包文件名解析 JAR/WAR 部署后的制品文件名。
     * 只取最后一段文件名并清除控制字符,解析不出可用文件名时直接拒绝发布,
     * 不再按执行编号兜底命名,避免目标机上出现启动脚本引用不到的文件。
     *
     * @param packageName 本次实际发布的包文件名
     * @return 可直接落盘到部署目录的制品文件名
     */
    public static String deployedPackageName(String packageName) {
        String name = trimToEmpty(packageName).replace('\\', '/');
        int lastSeparator = name.lastIndexOf('/');
        if (lastSeparator >= 0) name = name.substring(lastSeparator + 1);
        name = name.replaceAll("\\p{Cntrl}", "").trim();
        if (name.isEmpty() || name.length() > 180 || ".".equals(name) || "..".equals(name)) {
            throw new IllegalStateException("发布包文件名不合法,无法确定部署后的制品名:" + packageName);
        }
        return name;
    }

    /** 去除首尾空白,空值统一返回空字符串。 */
    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
