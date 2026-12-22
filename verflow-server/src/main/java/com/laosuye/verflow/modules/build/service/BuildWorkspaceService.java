package com.laosuye.verflow.modules.build.service;

import com.laosuye.verflow.modules.system.service.GlobalConfigService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** 受控构建目录服务，所有任务文件路径均限制在全局构建根目录内。 @author laosuye */
@Service
public class BuildWorkspaceService {
    private static final Logger LOGGER = LoggerFactory.getLogger(BuildWorkspaceService.class);
    /** Windows 文件锁的最大清理重试次数，覆盖 Git 和安全软件的短暂占用窗口。 */
    private static final int DELETE_RETRY_COUNT = 20;
    /** 首次重试等待时长，后续采用受限递增退避。 */
    private static final long DELETE_RETRY_DELAY_MILLIS = 500L;
    /** 等待后台清理完成的最长时间，避免异常占用无限拖住删除记录或同任务号重建。 */
    private static final long CLEANUP_WAIT_SECONDS = 300L;
    /** 后台清理中的任务临时目录，按任务号登记完成信号，供删除记录与同任务号重建等待。 */
    private final ConcurrentHashMap<String, CompletableFuture<Void>> pendingCleanups = new ConcurrentHashMap<>();

    @Autowired private GlobalConfigService globalConfigService;

    /** 获取已配置的构建根目录，未配置或格式异常时拒绝执行。 */
    public Path getWorkspaceRoot() {
        String configured = globalConfigService.getBuildRuntimeConfig().workspaceRoot();
        if (configured == null || configured.isBlank()) throw new IllegalStateException("请先完成全局配置中的构建设置");
        Path root = Path.of(configured).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) throw new IllegalStateException("构建临时根目录不可用，请先在全局配置中重新检测");
        return root;
    }

    /** 创建任务专属工作目录，并返回固定目录结构。 */
    public TaskWorkspace createTaskWorkspace(String taskNo) throws IOException {
        if (!taskNo.matches("^[A-Za-z0-9-]{1,64}$")) throw new IllegalArgumentException("任务号格式非法");
        // 删除记录后重打同版本会复用任务号，先等旧任务的后台清理结束再建目录，避免旧清理误删新源码
        awaitPendingCleanup(taskNo);
        Path root = getWorkspaceRoot();
        Path taskRoot = resolveWithin(root.resolve("workspaces"), "build-" + taskNo);
        Files.createDirectories(taskRoot);
        Path source = resolveWithin(taskRoot, "source");
        Path staging = resolveWithin(taskRoot, "staging");
        Path credential = resolveWithin(taskRoot, "credential");
        Path logs = resolveWithin(taskRoot, "logs");
        Files.createDirectories(source); Files.createDirectories(staging); Files.createDirectories(credential); Files.createDirectories(logs);
        return new TaskWorkspace(taskRoot, source, staging, credential, logs.resolve("build.log"));
    }

    /** 将受控相对路径解析到指定根目录内，拒绝路径穿越和绝对路径。 */
    public Path resolveWithin(Path root, String relativePath) {
        Path relative = Path.of(relativePath);
        if (relative.isAbsolute()) throw new IllegalArgumentException("不允许使用绝对路径");
        Path normalizedRoot = root.toAbsolutePath().normalize();
        Path resolved = normalizedRoot.resolve(relative).normalize();
        if (!resolved.startsWith(normalizedRoot)) throw new IllegalArgumentException("路径超出受控目录");
        return resolved;
    }

    /** 删除仅属于任务的临时目录，调用方必须传入受控 taskRoot。 */
    public void deleteTaskTemporaryDirectories(TaskWorkspace workspace) throws IOException {
        deleteRecursively(workspace.source()); deleteRecursively(workspace.staging()); deleteRecursively(workspace.credential());
    }

    /** 删除任务日志所在的完整工作目录，路径仅能由平台任务号推导。 */
    public void deleteTaskWorkspace(String taskNo) throws IOException {
        Path workspace = resolveTaskDirectory("workspaces", taskNo);
        // 先等后台清理结束，避免与整个工作目录删除并发导致遍历目录报不存在
        awaitPendingCleanup(taskNo);
        deleteRecursively(workspace);
    }

    /**
     * 在后台虚拟线程清理任务临时目录，调用线程立即返回。
     * 源码目录含 node_modules 等大量小文件，Windows 上逐个删除耗时明显，
     * 放在执行线程内会拖住发布流程继续推进与构建锁释放。
     */
    public void cleanupTemporaryDirectoriesAsync(String taskNo, TaskWorkspace workspace) {
        CompletableFuture<Void> signal = new CompletableFuture<>();
        // 同一任务号同一时刻只允许一次清理登记，重复登记直接忽略
        if (pendingCleanups.putIfAbsent(taskNo, signal) != null) return;
        try {
            Thread.ofVirtual().name("verflow-build-cleanup-" + taskNo).start(() -> {
                try {
                    deleteTaskTemporaryDirectories(workspace);
                } catch (IOException | RuntimeException exception) {
                    LOGGER.warn("后台清理打包临时目录失败 taskNo={} workspace={}", taskNo, workspace.taskRoot(), exception);
                } finally {
                    pendingCleanups.remove(taskNo, signal);
                    signal.complete(null);
                }
            });
        } catch (RuntimeException exception) {
            // 虚拟线程启动失败不能影响任务终态与构建锁释放，只记录告警并清除登记
            pendingCleanups.remove(taskNo, signal);
            LOGGER.warn("提交打包临时目录后台清理失败 taskNo={}", taskNo, exception);
        }
    }

    /** 等待指定任务号的后台临时目录清理结束，避免删除记录或重建同名任务目录时与清理并发。 */
    public void awaitPendingCleanup(String taskNo) {
        CompletableFuture<Void> pending = pendingCleanups.get(taskNo);
        if (pending == null) return;
        try {
            pending.get(CLEANUP_WAIT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            LOGGER.warn("等待打包临时目录后台清理被中断 taskNo={}", taskNo);
        } catch (TimeoutException exception) {
            LOGGER.warn("等待打包临时目录后台清理超时 taskNo={}", taskNo);
        } catch (Exception exception) {
            LOGGER.warn("等待打包临时目录后台清理异常 taskNo={}", taskNo, exception);
        }
    }

    /** 删除任务制品所在的完整归档目录，路径仅能由平台任务号推导。 */
    public void deleteTaskArtifactDirectory(String taskNo) throws IOException {
        deleteRecursively(resolveTaskDirectory("artifacts", taskNo));
    }

    /** 递归删除受控目录；符号链接只删除链接本身，避免越界。 */
    public void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) return;
        List<Path> paths;
        try (var walk = Files.walk(path)) {
            paths = walk.sorted(Comparator.reverseOrder()).toList();
        }
        for (Path item : paths) deleteWithRetry(item);
    }

    /** 构造固定任务目录，拒绝非平台生成的任务号，避免删除范围越界。 */
    private Path resolveTaskDirectory(String category, String taskNo) {
        if (taskNo == null || !taskNo.matches("^[A-Za-z0-9-]{1,64}$")) {
            throw new IllegalArgumentException("任务号格式非法");
        }
        if (!"workspaces".equals(category) && !"artifacts".equals(category)) {
            throw new IllegalArgumentException("任务目录类别非法");
        }
        String directoryName = "workspaces".equals(category) ? "build-" + taskNo : taskNo;
        return resolveWithin(getWorkspaceRoot().resolve(category), directoryName);
    }

    /** Windows 上 Git 或安全软件可能短暂占用刚完成构建的文件，关闭遍历句柄后采用受限退避重试删除。 */
    private void deleteWithRetry(Path path) throws IOException {
        IOException lastException = null;
        for (int attempt = 1; attempt <= DELETE_RETRY_COUNT; attempt++) {
            try {
                clearReadOnlyAttribute(path);
                Files.deleteIfExists(path);
                return;
            } catch (IOException exception) {
                lastException = exception;
                if (attempt == DELETE_RETRY_COUNT) break;
                try {
                    Thread.sleep(Math.min(DELETE_RETRY_DELAY_MILLIS * attempt, 2000L));
                } catch (InterruptedException interruptedException) {
                    Thread.currentThread().interrupt();
                    throw new IOException("清理任务临时目录时被中断", interruptedException);
                }
            }
        }
        throw new IOException("任务临时目录仍被占用，请关闭访问该目录的程序后重试删除：" + path.getFileName(), lastException);
    }

    /** Windows 下 Git 文件可能被标记为只读；清除属性不影响非 Windows 平台。 */
    private void clearReadOnlyAttribute(Path path) {
        try {
            Files.setAttribute(path, "dos:readonly", false);
        } catch (UnsupportedOperationException | IOException ignored) {
            // 不支持 DOS 属性的文件系统直接按默认删除流程处理。
        }
    }

    /** 从暂存文件原子移动至制品目录。 */
    public Path archive(Path stagingFile, String taskNo, String artifactName) throws IOException {
        Path root = getWorkspaceRoot();
        Path artifactDirectory = resolveWithin(root.resolve("artifacts"), taskNo);
        Files.createDirectories(artifactDirectory);
        Path target = resolveWithin(artifactDirectory, artifactName);
        try {
            Files.move(stagingFile, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException exception) {
            Files.move(stagingFile, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    /** 工作目录结构。 */
    public record TaskWorkspace(Path taskRoot, Path source, Path staging, Path credential, Path logFile) { }
}
