package com.laosuye.verflow.modules.system.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.system.dto.BuildRuntimeConfigRequest;
import com.laosuye.verflow.modules.system.dto.BuildRuntimeConfigResponse;
import com.laosuye.verflow.modules.system.dto.BuildWorkspaceCheckResponse;
import com.laosuye.verflow.modules.system.dto.JavaHomeCheckResponse;
import com.laosuye.verflow.modules.system.entity.SystemConfig;
import com.laosuye.verflow.modules.system.mapper.SystemConfigMapper;
import jakarta.annotation.Resource;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 全局配置服务，维护构建临时根目录和构建 JDK 等平台级运行参数。
 * 构建 JDK 只作用于打包时调起的 Maven 子进程，不改变 VerFlow 服务自身的运行 JDK。
 *
 * @author laosuye
 */
@Service
public class GlobalConfigService {

    private static final Logger LOGGER = LoggerFactory.getLogger(GlobalConfigService.class);
    /** 构建临时根目录对应的全局配置键。 */
    private static final String BUILD_WORKSPACE_ROOT_KEY = "BUILD_WORKSPACE_ROOT";
    /** 构建临时根目录的页面展示说明。 */
    private static final String BUILD_WORKSPACE_ROOT_DESCRIPTION = "平台服务端本机构建临时根目录";
    /** 构建 JDK 安装目录对应的全局配置键。 */
    private static final String BUILD_JAVA_HOME_KEY = "BUILD_JAVA_HOME";
    /** 构建 JDK 安装目录的页面展示说明。 */
    private static final String BUILD_JAVA_HOME_DESCRIPTION = "平台执行打包时 Maven 子进程使用的 JDK 安装目录";
    /** 探测 java -version 的最长等待时间，避免异常 JDK 卡住页面保存。 */
    private static final long JAVA_VERSION_TIMEOUT_SECONDS = 10L;
    /** Maven 3.9 要求的最低 JDK 主版本。 */
    private static final int MIN_BUILD_JAVA_MAJOR_VERSION = 8;
    /**
     * 从 java -version 输出中提取版本号。
     * 只取主版本与次版本两段，不要求在版本号后紧跟引号：
     * 实际输出可能是 "21.0.7"、"17.0.15" 这种三段格式，也可能是 "1.8.0_191" 这种旧格式。
     */
    private static final Pattern JAVA_VERSION_PATTERN = Pattern.compile("version\\s+\"(\\d+)(?:\\.(\\d+))?");

    /** 全局系统配置数据访问对象。 */
    @Resource
    private SystemConfigMapper systemConfigMapper;

    /** 查询当前已保存的构建运行配置。 */
    public BuildRuntimeConfigResponse getBuildRuntimeConfig() {
        SystemConfig workspace = findByKey(BUILD_WORKSPACE_ROOT_KEY);
        SystemConfig javaHome = findByKey(BUILD_JAVA_HOME_KEY);
        return new BuildRuntimeConfigResponse(workspace == null ? null : workspace.getConfigValue(),
                normalizeStoredJavaHome(javaHome));
    }

    /**
     * 保存构建运行配置；保存前必须验证构建目录可创建、构建 JDK 可执行。
     * 构建 JDK 允许留空，表示构建子进程沿用服务进程自身的 JAVA_HOME。
     */
    @Transactional(rollbackFor = Exception.class)
    public BuildRuntimeConfigResponse saveBuildRuntimeConfig(BuildRuntimeConfigRequest request) {
        Path workspaceRoot = verifyWorkspaceRoot(request.workspaceRoot());
        String javaHome = isBlank(request.buildJavaHome())
                ? null : verifyJavaHome(request.buildJavaHome()).home().toString();
        saveConfig(BUILD_WORKSPACE_ROOT_KEY, workspaceRoot.toString(), BUILD_WORKSPACE_ROOT_DESCRIPTION);
        saveConfig(BUILD_JAVA_HOME_KEY, javaHome, BUILD_JAVA_HOME_DESCRIPTION);
        LOGGER.info("保存构建运行配置 workspaceRoot={} javaHome={}", workspaceRoot, javaHome);
        return new BuildRuntimeConfigResponse(workspaceRoot.toString(), javaHome);
    }

    /** 使用当前未保存的表单内容检测构建临时根目录是否可用。 */
    public BuildWorkspaceCheckResponse checkBuildWorkspaceRoot(BuildRuntimeConfigRequest request) {
        Path workspaceRoot = verifyWorkspaceRoot(request.workspaceRoot());
        return new BuildWorkspaceCheckResponse(workspaceRoot.toString(), "目录可用");
    }

    /** 检测未保存的构建 JDK 路径是否可执行，并返回识别到的主版本号。 */
    public JavaHomeCheckResponse checkJavaHome(String javaHome) {
        JavaHomeDescriptor descriptor = verifyJavaHome(javaHome);
        return new JavaHomeCheckResponse(descriptor.home().toString(), descriptor.majorVersion(),
                "JDK " + descriptor.majorVersion() + " 可用");
    }

    /**
     * 解析本次构建实际使用的 JDK：构建配置显式指定时优先，否则回落到全局配置。
     *
     * @param overrideJavaHome 构建配置中指定的 JDK 路径，可为空
     * @return 规范化后的 JDK 路径；两处都未配置时返回 null，表示沿用服务进程自身的 JAVA_HOME
     */
    public String resolveEffectiveJavaHome(String overrideJavaHome) {
        if (!isBlank(overrideJavaHome)) return overrideJavaHome.trim();
        String globalJavaHome = getBuildRuntimeConfig().buildJavaHome();
        return isBlank(globalJavaHome) ? null : globalJavaHome;
    }

    /**
     * 校验 JDK 安装目录：必须是本机绝对路径、包含可执行的 bin/java，且主版本不低于 JDK 8。
     *
     * @param javaHome 待校验的 JDK 安装目录
     * @return 校验通过的 JDK 描述，路径已规范化为绝对路径
     */
    public JavaHomeDescriptor verifyJavaHome(String javaHome) {
        Path home = normalizeJavaHome(javaHome);
        Path javaExecutable = home.resolve("bin").resolve(isWindows() ? "java.exe" : "java");
        if (!Files.isRegularFile(javaExecutable)) {
            throw new IllegalArgumentException("构建 JDK 不可用：目录下不存在 bin 可执行文件，请填写 JDK 安装根目录");
        }
        if (!Files.isExecutable(javaExecutable)) {
            throw new IllegalArgumentException("构建 JDK 不可执行：请检查 bin 目录下 java 文件权限");
        }
        String versionText = readJavaVersion(javaExecutable, home);
        int majorVersion = parseJavaMajorVersion(versionText);
        if (majorVersion < MIN_BUILD_JAVA_MAJOR_VERSION) {
            throw new IllegalArgumentException("构建 JDK 版本过低：Maven 3.9 要求 JDK "
                    + MIN_BUILD_JAVA_MAJOR_VERSION + " 及以上，当前识别为 " + majorVersion);
        }
        return new JavaHomeDescriptor(home, majorVersion, versionText);
    }

    /** 按配置键查询未逻辑删除的全局配置。 */
    private SystemConfig findByKey(String configKey) {
        return systemConfigMapper.selectOne(Wrappers.<SystemConfig>lambdaQuery()
                .eq(SystemConfig::getConfigKey, configKey));
    }

    /** 写入或更新配置项；值为空且记录不存在时不落库，保持配置表干净。 */
    private void saveConfig(String configKey, String configValue, String description) {
        SystemConfig config = findByKey(configKey);
        if (config == null && configValue == null) return;
        String storedValue = configValue == null ? "" : configValue;
        if (config == null) {
            config = new SystemConfig();
            config.setConfigKey(configKey);
            config.setConfigValue(storedValue);
            config.setDescription(description);
            systemConfigMapper.insert(config);
            return;
        }
        config.setConfigValue(storedValue);
        config.setDescription(description);
        systemConfigMapper.updateById(config);
    }

    /** 数据库中的空串按未配置处理，避免页面回显空白路径。 */
    private String normalizeStoredJavaHome(SystemConfig config) {
        if (config == null || isBlank(config.getConfigValue())) return null;
        return config.getConfigValue();
    }

    /** 校验绝对路径并实际验证当前服务进程拥有目录读写和删除权限。 */
    private Path verifyWorkspaceRoot(String workspaceRoot) {
        Path normalizedPath = normalizeWorkspaceRoot(workspaceRoot);
        Path probeDirectory = null;
        try {
            Files.createDirectories(normalizedPath);
            probeDirectory = Files.createTempDirectory(normalizedPath, ".verflow-check-");
            Files.delete(probeDirectory);
            return normalizedPath;
        } catch (IOException | SecurityException exception) {
            cleanupProbeDirectory(probeDirectory);
            LOGGER.warn("构建临时根目录检测失败 workspaceRoot={}", normalizedPath, exception);
            throw new IllegalArgumentException("构建临时根目录不可用，请确认目录存在且服务进程具备读写权限");
        }
    }

    /** 规范目录并拒绝相对路径、根目录和父级跳转，避免后续任务越界清理文件。 */
    private Path normalizeWorkspaceRoot(String workspaceRoot) {
        try {
            Path path = Path.of(workspaceRoot.trim());
            if (!path.isAbsolute()) {
                throw new IllegalArgumentException("构建临时根目录必须是服务端本机的绝对路径");
            }
            Path normalizedPath = path.normalize();
            if (!path.equals(normalizedPath)) {
                throw new IllegalArgumentException("构建临时根目录不能包含父级跳转");
            }
            if (normalizedPath.getRoot() == null || normalizedPath.equals(normalizedPath.getRoot())) {
                throw new IllegalArgumentException("构建临时根目录不能设置为磁盘或系统根目录");
            }
            return normalizedPath;
        } catch (InvalidPathException exception) {
            throw new IllegalArgumentException("构建临时根目录格式非法");
        }
    }

    /** 规范 JDK 安装目录，拒绝相对路径、父级跳转和不存在的目录。 */
    private Path normalizeJavaHome(String javaHome) {
        if (isBlank(javaHome)) throw new IllegalArgumentException("构建 JDK 路径不能为空");
        try {
            Path path = Path.of(javaHome.trim());
            if (!path.isAbsolute()) {
                throw new IllegalArgumentException("构建 JDK 路径必须是服务端本机的绝对路径");
            }
            Path normalizedPath = path.normalize();
            if (!path.equals(normalizedPath)) {
                throw new IllegalArgumentException("构建 JDK 路径不能包含父级跳转");
            }
            if (!Files.isDirectory(normalizedPath)) {
                throw new IllegalArgumentException("构建 JDK 目录不存在：" + normalizedPath);
            }
            return normalizedPath;
        } catch (InvalidPathException exception) {
            throw new IllegalArgumentException("构建 JDK 路径格式非法");
        }
    }

    /** 执行 java -version 获取版本输出；输出同时包含标准错误流内容。 */
    private String readJavaVersion(Path javaExecutable, Path javaHome) {
        ProcessBuilder builder = new ProcessBuilder(javaExecutable.toString(), "-version");
        builder.redirectErrorStream(true);
        Process process = null;
        try {
            process = builder.start();
            if (!process.waitFor(JAVA_VERSION_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalArgumentException("构建 JDK 检测超时：java -version 未在 "
                        + JAVA_VERSION_TIMEOUT_SECONDS + " 秒内返回");
            }
            if (process.exitValue() != 0) {
                throw new IllegalArgumentException("构建 JDK 不可用：java -version 执行失败，退出码="
                        + process.exitValue());
            }
            StringBuilder output = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) output.append(line).append('\n');
            }
            return output.toString();
        } catch (IOException exception) {
            LOGGER.warn("构建 JDK 版本探测失败 javaHome={}", javaHome, exception);
            throw new IllegalArgumentException("构建 JDK 不可用：无法执行 java -version", exception);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("检测构建 JDK 时被中断", exception);
        } finally {
            if (process != null && process.isAlive()) process.destroyForcibly();
        }
    }

    /** 解析 java -version 输出中的主版本号，1.8.0_191 归为 8，21.0.7 归为 21。 */
    private int parseJavaMajorVersion(String versionText) {
        Matcher matcher = JAVA_VERSION_PATTERN.matcher(versionText);
        if (!matcher.find()) {
            throw new IllegalArgumentException("无法识别构建 JDK 版本，请确认所选目录是完整的 JDK 安装目录");
        }
        int firstSegment = Integer.parseInt(matcher.group(1));
        return firstSegment == 1 && matcher.group(2) != null ? Integer.parseInt(matcher.group(2)) : firstSegment;
    }

    /** 判断当前操作系统是否为 Windows，用于定位 java 可执行文件名和 PATH 分隔符。 */
    private boolean isWindows() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
    }

    /** 空值判断。 */
    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** 清理检测失败时已创建的空目录；清理异常保留完整日志便于运维排查。 */
    private void cleanupProbeDirectory(Path probeDirectory) {
        if (probeDirectory == null) {
            return;
        }
        try {
            Files.deleteIfExists(probeDirectory);
        } catch (IOException exception) {
            LOGGER.warn("清理构建目录检测临时文件失败 probeDirectory={}", probeDirectory, exception);
        }
    }

    /**
     * 通过校验的构建 JDK 描述。
     *
     * @param home 规范化后的 JDK 安装目录
     * @param majorVersion 主版本号
     * @param versionText java -version 的完整输出，便于排查
     */
    public record JavaHomeDescriptor(Path home, int majorVersion, String versionText) {
    }
}
