package com.laosuye.verflow.modules.system.service;

import com.laosuye.verflow.modules.system.dto.JavaHomeOptionResponse;
import com.laosuye.verflow.modules.system.dto.JavaHomeScanResponse;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 本机 JDK 扫描服务。
 * 汇总环境变量、PATH、常见厂商安装目录、用户目录以及 IDEA 记住的 JDK 配置，
 * 逐个用 {@link GlobalConfigService#verifyJavaHome(String)} 校验后返回，供页面直接选择。
 * 扫描只读取目录与执行 java -version，不会修改任何文件。
 *
 * @author laosuye
 */
@Service
public class BuildJavaHomeScanner {

    private static final Logger LOGGER = LoggerFactory.getLogger(BuildJavaHomeScanner.class);
    /** IDEA 记住的 JDK 配置位置；用正则提取 homePath，避免为一个配置文件引入 XML 解析依赖。 */
    private static final Pattern JDK_TABLE_HOME_PATTERN = Pattern.compile("<homePath\\s+value=\"([^\"]+)\"");
    /** 单次扫描最多校验的候选目录数，防止异常环境拖慢页面响应。 */
    private static final int MAX_CANDIDATES = 80;
    /** 并发探测 java -version 的上限；每个探测都会启动一次子进程，并发过高会拖慢服务端。 */
    private static final int MAX_CONCURRENT_PROBES = 6;
    /** 单次扫描的整体时间预算，超过后放弃剩余候选，保证页面不会长时间等待。 */
    private static final long SCAN_TIMEOUT_SECONDS = 30L;
    /** /opt 等公共目录下只挑名字像 JDK 的子目录，避免把无关软件当成候选逐个探测。 */
    private static final Predicate<Path> JDK_NAME_FILTER = path -> {
        String name = path.getFileName() == null ? "" : path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.contains("jdk") || name.contains("java") || name.contains("jre")
                || name.contains("graal") || name.contains("zulu") || name.contains("corretto")
                || name.contains("temurin") || name.contains("adoptium");
    };

    /** 全局配置服务，复用其 JDK 校验逻辑保证扫描结果与保存校验完全一致。 */
    @Autowired
    private GlobalConfigService globalConfigService;

    /** 扫描本机可用 JDK，按主版本升序返回。 */
    public JavaHomeScanResponse scan() {
        List<Path> candidates = collectCandidates();
        Map<String, JavaHomeOptionResponse> uniqueOptions = new LinkedHashMap<>();
        // 候选目录可能多达数十个，每个探测都要启动子进程，固定并发上限避免瞬间拉起过多进程
        int parallelism = Math.min(MAX_CONCURRENT_PROBES, Math.max(1, candidates.size()));
        long deadline = System.nanoTime() + Duration.ofSeconds(SCAN_TIMEOUT_SECONDS).toNanos();
        try (var executor = Executors.newFixedThreadPool(parallelism)) {
            List<Future<JavaHomeOptionResponse>> futures = candidates.stream()
                    .map(candidate -> executor.submit(() -> describeQuietly(candidate)))
                    .toList();
            for (Future<JavaHomeOptionResponse> future : futures) {
                JavaHomeOptionResponse option = awaitQuietly(future, deadline);
                if (option != null) uniqueOptions.putIfAbsent(option.javaHome(), option);
            }
        }
        List<JavaHomeOptionResponse> options = uniqueOptions.values().stream()
                .sorted(Comparator.comparingInt(JavaHomeOptionResponse::javaMajorVersion)
                        .thenComparing(JavaHomeOptionResponse::javaHome))
                .toList();
        LOGGER.info("本机 JDK 扫描完成 platform={} candidates={} matched={}",
                platform(), candidates.size(), options.size());
        return new JavaHomeScanResponse(platform(), options);
    }

    /** 收集候选 JDK 安装目录，保持顺序并去重。 */
    private List<Path> collectCandidates() {
        Set<Path> candidates = new LinkedHashSet<>();
        addCandidate(candidates, System.getenv("JAVA_HOME"));
        addCandidate(candidates, System.getenv("JDK_HOME"));
        addFromPath(candidates);
        if (isWindows()) {
            addWindowsCandidates(candidates);
        } else if (isMac()) {
            addMacCandidates(candidates);
        } else {
            addLinuxCandidates(candidates);
        }
        addIdeaConfiguredJdks(candidates);
        addSiblingCandidates(candidates);
        return candidates.stream().limit(MAX_CANDIDATES).toList();
    }

    /**
     * 补充候选：JDK 通常集中放在同一个父目录下（例如 D:\Environment\JDK、/opt/jdk）。
     * 把已发现候选的同级目录一并纳入，避免用户自定义目录里的 JDK 必须靠硬编码才扫得到。
     */
    private void addSiblingCandidates(Set<Path> candidates) {
        Set<Path> parents = new LinkedHashSet<>();
        for (Path candidate : candidates) {
            Path parent = candidate.getParent();
            if (parent != null && Files.isDirectory(parent)) parents.add(parent);
        }
        for (Path parent : parents) addChildren(candidates, parent, JDK_NAME_FILTER);
    }

    /** Windows：常见厂商安装目录、IDEA 下载目录。 */
    private void addWindowsCandidates(Set<Path> candidates) {
        addChildren(candidates, envPath("ProgramFiles", "Java"));
        addChildren(candidates, envPath("ProgramFiles", "Eclipse Adoptium"));
        addChildren(candidates, envPath("ProgramFiles", "Microsoft"));
        addChildren(candidates, envPath("ProgramFiles", "Zulu"));
        addChildren(candidates, envPath("ProgramFiles", "BellSoft"));
        addChildren(candidates, envPath("ProgramFiles", "Amazon Corretto"));
        addChildren(candidates, envPath("ProgramFiles", "Semeru"));
        addChildren(candidates, envPath("ProgramFiles(x86)", "Java"));
        addChildren(candidates, envPath("LOCALAPPDATA", "Programs", "Eclipse Adoptium"));
        addChildren(candidates, envPath("USERPROFILE", ".jdks"));
    }

    /** Linux：发行版包管理目录、SDKMAN 与用户目录。 */
    private void addLinuxCandidates(Set<Path> candidates) {
        addChildren(candidates, Path.of("/usr/lib/jvm"));
        addChildren(candidates, Path.of("/usr/lib64/jvm"));
        addChildren(candidates, Path.of("/usr/java"));
        addChildren(candidates, Path.of("/opt"), JDK_NAME_FILTER);
        addChildren(candidates, userHomePath(".jdks"));
        addChildren(candidates, userHomePath(".sdkman", "candidates", "java"));
        addChildren(candidates, userHomePath(".local", "jdks"));
        addChildren(candidates, userHomePath("java"));
    }

    /** macOS：系统虚拟机型目录与 Homebrew 安装目录。 */
    private void addMacCandidates(Set<Path> candidates) {
        Path contentsHome = Path.of("Contents", "Home");
        addChildren(candidates, Path.of("/Library/Java/JavaVirtualMachines"), null, contentsHome);
        addChildren(candidates, userHomePath("Library", "Java", "JavaVirtualMachines"), null, contentsHome);
        Path homebrewSuffix = Path.of("libexec", "openjdk.jdk", "Contents", "Home");
        addChildren(candidates, Path.of("/opt/homebrew/opt"), JDK_NAME_FILTER, homebrewSuffix);
        addChildren(candidates, Path.of("/usr/local/opt"), JDK_NAME_FILTER, homebrewSuffix);
    }

    /** 汇总 IDEA 各版本 options/jdk.table.xml 中记录的 JDK 路径。 */
    private void addIdeaConfiguredJdks(Set<Path> candidates) {
        List<Path> roots = new ArrayList<>();
        String userHome = System.getProperty("user.home");
        if (isWindows()) {
            String appData = System.getenv("APPDATA");
            if (!isBlank(appData)) roots.add(Path.of(appData, "JetBrains"));
        } else if (isMac()) {
            if (!isBlank(userHome)) roots.add(Path.of(userHome, "Library", "Application Support", "JetBrains"));
        } else {
            if (!isBlank(userHome)) roots.add(Path.of(userHome, ".config", "JetBrains"));
        }
        for (Path root : roots) {
            if (!Files.isDirectory(root)) continue;
            try (var stream = Files.list(root)) {
                for (Path ideDirectory : stream.filter(Files::isDirectory).toList()) {
                    readJdkTable(ideDirectory.resolve("options").resolve("jdk.table.xml"), candidates);
                }
            } catch (IOException exception) {
                LOGGER.debug("读取 IDEA 配置目录失败 root={}", root, exception);
            }
        }
    }

    /** 从 jdk.table.xml 中提取 homePath；文件缺失或解析失败不影响其他来源。 */
    private void readJdkTable(Path jdkTable, Set<Path> candidates) {
        if (!Files.isRegularFile(jdkTable)) return;
        try {
            Matcher matcher = JDK_TABLE_HOME_PATTERN.matcher(Files.readString(jdkTable));
            while (matcher.find()) {
                addCandidate(candidates, matcher.group(1));
            }
        } catch (IOException | RuntimeException exception) {
            LOGGER.debug("解析 IDEA JDK 配置失败 jdkTable={}", jdkTable, exception);
        }
    }

    /** 从 PATH 中定位 java 可执行文件，其所在目录的上级即 JDK 安装根目录。 */
    private void addFromPath(Set<Path> candidates) {
        String pathValue = System.getenv("PATH");
        if (isBlank(pathValue)) return;
        for (String entry : pathValue.split(Pattern.quote(java.io.File.pathSeparator))) {
            if (isBlank(entry)) continue;
            try {
                Path binDirectory = Path.of(entry.replaceAll("^\"|\"$", ""));
                if (!Files.isRegularFile(binDirectory.resolve(isWindows() ? "java.exe" : "java"))) continue;
                Path home = binDirectory.getParent();
                if (home != null) candidates.add(home);
            } catch (RuntimeException ignored) {
                // PATH 中的非法条目不能阻断其他目录的解析。
            }
        }
    }

    /** 添加单个候选目录，空值和非法路径直接忽略。 */
    private void addCandidate(Set<Path> candidates, String candidate) {
        if (isBlank(candidate)) return;
        try {
            candidates.add(Path.of(candidate.trim()));
        } catch (RuntimeException ignored) {
            // 非法路径忽略，后续校验会处理真正不可用的目录。
        }
    }

    /** 列出 root 下的直接子目录，可附带名称过滤与固定后缀（如 macOS 的 Contents/Home）。 */
    private void addChildren(Set<Path> candidates, Path root, Predicate<Path> filter, Path... suffix) {
        if (root == null || !Files.isDirectory(root)) return;
        try (var stream = Files.list(root)) {
            for (Path child : stream.filter(Files::isDirectory).toList()) {
                if (filter != null && !filter.test(child)) continue;
                Path resolved = child;
                for (Path suffixSegment : suffix) resolved = resolved.resolve(suffixSegment);
                candidates.add(resolved);
            }
        } catch (IOException exception) {
            LOGGER.debug("扫描 JDK 目录失败 root={}", root, exception);
        }
    }

    /** 无过滤、无后缀的目录列举。 */
    private void addChildren(Set<Path> candidates, Path root) {
        addChildren(candidates, root, null);
    }

    /** 拼接环境变量指向的目录，环境变量缺失时返回 null。 */
    private Path envPath(String environmentKey, String... segments) {
        String base = System.getenv(environmentKey);
        if (isBlank(base)) return null;
        Path path = Path.of(base);
        for (String segment : segments) path = path.resolve(segment);
        return path;
    }

    /** 拼接用户主目录下的路径。 */
    private Path userHomePath(String... segments) {
        String userHome = System.getProperty("user.home");
        if (isBlank(userHome)) return null;
        Path path = Path.of(userHome);
        for (String segment : segments) path = path.resolve(segment);
        return path;
    }

    /** 校验单个候选，非 JDK 目录或探测失败返回 null。 */
    private JavaHomeOptionResponse describeQuietly(Path candidate) {
        try {
            GlobalConfigService.JavaHomeDescriptor descriptor =
                    globalConfigService.verifyJavaHome(candidate.toString());
            return new JavaHomeOptionResponse(descriptor.home().toString(), descriptor.majorVersion(),
                    firstLine(descriptor.versionText()));
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /** 等待扫描结果；超过整体时间预算时取消剩余探测，中断时恢复中断标记并返回 null。 */
    private JavaHomeOptionResponse awaitQuietly(Future<JavaHomeOptionResponse> future, long deadline) {
        long remainingNanos = deadline - System.nanoTime();
        if (remainingNanos <= 0) {
            future.cancel(true);
            return null;
        }
        try {
            return future.get(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return null;
        } catch (TimeoutException exception) {
            future.cancel(true);
            return null;
        } catch (Exception exception) {
            return null;
        }
    }

    /** 截取 java -version 输出的第一行作为发行版说明。 */
    private String firstLine(String versionText) {
        if (versionText == null || versionText.isBlank()) return "";
        String line = versionText.strip().split("\\R", 2)[0].trim();
        return line.length() <= 120 ? line : line.substring(0, 120);
    }

    /** 当前平台标识，前端据此提示路径格式。 */
    private String platform() {
        if (isWindows()) return "WINDOWS";
        if (isMac()) return "MACOS";
        return "LINUX";
    }

    /** 判断当前操作系统是否为 Windows。 */
    private boolean isWindows() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
    }

    /** 判断当前操作系统是否为 macOS。 */
    private boolean isMac() {
        String osName = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        return osName.contains("mac") || osName.contains("darwin");
    }

    /** 空值判断。 */
    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
