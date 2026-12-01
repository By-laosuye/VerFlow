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
 * @param executionNo 本次执行编号,用于远端临时文件命名
 * @param versionNo 本次发布的版本号,同时作为远端备份目录名
 * @param applicationType 应用类型:ZIP、JAR、WAR
 * @param root 受控部署根目录:ZIP 为部署根目录,JAR/WAR 为服务根目录
 * @param targetPath 发布内容落点:ZIP 为资源目录,JAR/WAR 为部署目录
 * @param uploadPath 远端上传目录,发布包先写入此处再校验
 * @param backupPath 本次执行的受控备份目录
 * @param scriptPath 受控脚本目录
 * @param startScript 启动脚本文件名,为空时不执行启动步骤
 * @param logFilePath 启动脚本输出追加的日志文件,为空时丢弃输出
 * @param deployedPackageName JAR/WAR 部署后的制品文件名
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
 * @author laosuye
 */
public record ReleaseDeployPlan(String executionNo, String versionNo, String applicationType, String root,
        String targetPath, String uploadPath, String backupPath, String scriptPath, String startScript,
        String logFilePath, String deployedPackageName, String healthProtocol, int healthPort, String healthPath,
        String healthMethod, Set<Integer> expectedStatusCodes, int healthTimeoutSeconds, int retryIntervalSeconds,
        int retryCount, int startupWaitSeconds, int maxParallelism) {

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

    /**
     * 判断是否为 ZIP 静态资源发布。
     *
     * @return ZIP 类型返回 true
     */
    public boolean zipPackage() {
        return ZIP_TYPE.equals(applicationType);
    }

    /**
     * 发布包在目标主机上的临时存放路径,文件名由执行编号与扩展名生成,不使用用户提供的文件名。
     *
     * @return 远端临时文件绝对路径
     */
    public String remotePackagePath() {
        return uploadPath + "/" + executionNo + "." + applicationType.toLowerCase(Locale.ROOT);
    }

    /**
     * ZIP 发布包解压目录,固定位于上传目录下且按执行编号隔离。
     *
     * @return 远端解压目录绝对路径
     */
    public String unpackPath() {
        return uploadPath + "/unpack-" + executionNo;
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
        // 备份目录按版本号命名,版本号缺失或不可用时回退到执行编号,保证目录名始终可用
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
            logFilePath = resolveOptionalFile(root, optional(variables, "logPath", "logs/application.log"));
        }
        if (zip && (uploadPath.equals(targetPath) || uploadPath.startsWith(targetPath + "/"))) {
            throw new IllegalArgumentException("ZIP 发布的临时上传目录不能位于资源目录内");
        }
        String backupPath = resolve(root, BACKUP_DIRECTORY_NAME + "/" + backupName, "备份目录");
        String protocol = trimToEmpty(variables.get("healthProtocol")).toUpperCase(Locale.ROOT);
        return new ReleaseDeployPlan(executionNo, backupName, applicationType, root, targetPath, uploadPath, backupPath,
                scriptPath, startScript, logFilePath, safePackageName(application, executionNo),
                protocol, parsePort(variables.get("healthPort")),
                protocol.isEmpty() ? "/" : normalizeHealthPath(variables.get("healthPath")),
                trimToEmpty(variables.get("healthMethod")).isEmpty() ? "GET"
                        : variables.get("healthMethod").trim().toUpperCase(Locale.ROOT),
                parseStatusCodes(variables.get("expectedStatusCodes")),
                parseInt(variables.get("healthTimeoutSeconds"), 10, 1, 60, "健康检查超时时间"),
                parseInt(variables.get("retryIntervalSeconds"), 5, 1, 300, "健康检查重试间隔"),
                parseInt(variables.get("retryCount"), 30, 0, 60, "健康检查重试次数"),
                parseInt(variables.get("startupWaitSeconds"), 15, 3, 120, "启动日志等待时间"),
                resolveParallelism(snapshot));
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

    /** 解析可选的日志文件路径,缺失时返回 null 表示丢弃脚本输出。 */
    private static String resolveOptionalFile(String root, String relative) {
        String normalizedRelative = normalizeRelative(relative, "日志路径");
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

    /** 生成 JAR/WAR 部署后的制品文件名,去除路径分隔符与控制字符后仍不合法时回退为执行编号。 */
    private static String safePackageName(ReleaseApplication application, String executionNo) {
        String fallback = executionNo + "." + String.valueOf(application.getApplicationType()).toLowerCase(Locale.ROOT);
        String candidate = application.getPackageName();
        if (candidate == null) return fallback;
        String name = candidate.replace('\\', '/');
        int lastSeparator = name.lastIndexOf('/');
        if (lastSeparator >= 0) name = name.substring(lastSeparator + 1);
        name = name.replaceAll("\\p{Cntrl}", "").trim();
        if (name.isEmpty() || name.length() > 180 || ".".equals(name) || "..".equals(name)) return fallback;
        return name;
    }

    /** 去除首尾空白,空值统一返回空字符串。 */
    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
