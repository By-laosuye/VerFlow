package com.laosuye.verflow.modules.build.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.modules.build.dto.BuildStepSnapshot;
import com.laosuye.verflow.modules.build.dto.BuildTaskSnapshot;
import com.laosuye.verflow.modules.build.entity.BuildArtifact;
import com.laosuye.verflow.modules.build.entity.BuildTask;
import com.laosuye.verflow.modules.build.mapper.BuildTaskMapper;
import com.laosuye.verflow.modules.delivery.entity.GitCredential;
import com.laosuye.verflow.modules.delivery.service.GitCredentialService;
import com.laosuye.verflow.modules.message.dto.MessageCommand;
import com.laosuye.verflow.modules.message.enums.MessageType;
import com.laosuye.verflow.modules.message.service.MessageDispatcher;
import jakarta.annotation.Resource;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

/** 内置线程池打包执行器，只通过 ProcessBuilder 参数数组执行已保存的受控步骤。 @author laosuye */
@Service
public class BuildExecutionService {
    private static final Logger LOGGER = LoggerFactory.getLogger(BuildExecutionService.class);
    /** 子进程连续无输出超过该秒数后写入第一条运行中提示。 */
    private static final long PROCESS_SILENCE_FIRST_SECONDS = 10L;
    /** 长时间无输出时后续运行中提示的间隔秒数。 */
    private static final long PROCESS_SILENCE_HEARTBEAT_SECONDS = 15L;
    @Resource private BuildTaskMapper buildTaskMapper;
    @Resource private ObjectMapper objectMapper;
    @Autowired private BuildWorkspaceService buildWorkspaceService;
    @Autowired private BuildLogService buildLogService;
    @Autowired private BuildArtifactService buildArtifactService;
    @Autowired private BuildConcurrencyService buildConcurrencyService;
    @Autowired private GitCredentialService gitCredentialService;
    @Autowired private ThreadPoolTaskExecutor verflowTaskExecutor;
    /** 消息分发器，打包终态写入数据库后推送站内消息。 */
    @Autowired private MessageDispatcher messageDispatcher;

    /** 提交异步执行任务，HTTP 请求线程不承担构建工作。 */
    public void submit(Long taskId) { verflowTaskExecutor.execute(() -> execute(taskId)); }

    /** 执行打包任务，并确保锁、取消标记与临时目录在 finally 中处理。 */
    public void execute(Long taskId) {
        BuildTask task = buildTaskMapper.selectById(taskId); if (task == null) return;
        if (!"待排队".equals(task.getStatus())) return;
        if (!buildConcurrencyService.acquire(task.getApplicationId(), task.getTaskNo())) { fail(task, "该应用已有执行中的打包任务"); return; }
        BuildWorkspaceService.TaskWorkspace workspace = null;
        try {
            if (buildConcurrencyService.isCancelRequested(task.getTaskNo())) { finish(task, "已取消", null); return; }
            task.setStatus("执行中"); task.setStartTime(LocalDateTime.now()); buildTaskMapper.updateById(task);
            workspace = buildWorkspaceService.createTaskWorkspace(task.getTaskNo());
            task.setWorkspacePath(buildWorkspaceService.getWorkspaceRoot().relativize(workspace.taskRoot()).toString().replace('\\', '/'));
            task.setLogFilePath(buildWorkspaceService.getWorkspaceRoot().relativize(workspace.logFile()).toString().replace('\\', '/')); buildTaskMapper.updateById(task);
            buildLogService.append(workspace.logFile(), "开始执行打包任务 " + task.getTaskNo());
            BuildTaskSnapshot snapshot = objectMapper.readValue(task.getConfigSnapshotJson(), BuildTaskSnapshot.class);
            Map<String, String> buildEnvironment = resolveBuildEnvironment(snapshot.jdkHome(), workspace.logFile());
            cloneRepository(task, workspace, snapshot.timeoutSeconds());
            for (BuildStepSnapshot step : snapshot.steps()) executeStep(task, workspace, step, snapshot.timeoutSeconds(), buildEnvironment);
            if (buildConcurrencyService.isCancelRequested(task.getTaskNo())) throw new BuildCancelledException();
            long archiveStartedAt = System.nanoTime();
            buildLogService.append(workspace.logFile(), "开始归档制品：源路径 " + snapshot.artifactSourcePath()
                    + "，归档方式 " + snapshot.artifactPackagingMode());
            BuildArtifact artifact = buildArtifactService.archive(task, snapshot, workspace.source(), workspace.staging());
            long archiveSeconds = Duration.ofNanos(System.nanoTime() - archiveStartedAt).toSeconds();
            buildLogService.append(workspace.logFile(), "制品归档完成：" + artifact.getArtifactName()
                    + "，大小 " + (artifact.getFileSize() == null ? 0L : artifact.getFileSize())
                    + " 字节，耗时 " + archiveSeconds + " 秒，任务执行成功");
            finish(task, "成功", null);
        } catch (BuildCancelledException exception) { finish(task, "已取消", null); appendSafely(workspace, "任务已取消"); }
        catch (BuildTimeoutException exception) { finish(task, "超时", exception.getMessage()); appendSafely(workspace, "任务超时：" + exception.getMessage()); }
        catch (Exception exception) { LOGGER.error("打包任务执行失败 taskNo={}", task.getTaskNo(), exception); fail(task, conciseReason(exception)); appendSafely(workspace, "任务失败：" + conciseReason(exception)); }
        finally {
            // 临时目录清理移交后台虚拟线程，任务终态与构建锁不再等待 node_modules 等大目录删除
            if (workspace != null) buildWorkspaceService.cleanupTemporaryDirectoriesAsync(task.getTaskNo(), workspace);
            buildConcurrencyService.release(task.getApplicationId(), task.getTaskNo()); buildConcurrencyService.clearCancel(task.getTaskNo());
        }
    }
    private void cloneRepository(BuildTask task, BuildWorkspaceService.TaskWorkspace workspace, int timeoutSeconds) throws Exception {
        // Git 在非交互子进程中默认抑制进度输出，显式开启以便任务日志展示拉取阶段。
        String branch = task.getBranchName(); List<String> command = List.of("git", "clone", "--progress", "--depth", "1", "--branch", branch, task.getRepositoryUrl(), workspace.source().toString());
        buildLogService.append(workspace.logFile(), "Git 仓库：" + sanitizeRepositoryUrl(task.getRepositoryUrl())
                + "，分支：" + branch + "，检出目录：" + workspace.source());
        runProcess(task, workspace.logFile(), command, workspace.taskRoot(), timeoutSeconds, "拉取 Git 仓库", createGitEnvironment(task, workspace));
        task.setCommitId(runForOutput(task, workspace.logFile(), List.of("git", "rev-parse", "HEAD"), workspace.source(), 30).trim());
        task.setCommitMessage(runForOutput(task, workspace.logFile(), List.of("git", "log", "-1", "--pretty=%s"), workspace.source(), 30).trim()); buildTaskMapper.updateById(task);
        buildLogService.append(workspace.logFile(), "Git 检出完成，提交 " + task.getCommitId() + " " + task.getCommitMessage());
    }

    /** 去除仓库地址中的账号密码片段，构建日志只保留可定位的仓库地址。 */
    private String sanitizeRepositoryUrl(String repositoryUrl) {
        if (repositoryUrl == null || repositoryUrl.isBlank()) return "-";
        return repositoryUrl.replaceAll("//[^/@]+@", "//***@");
    }
    private void executeStep(BuildTask task, BuildWorkspaceService.TaskWorkspace workspace, BuildStepSnapshot step, int totalTimeout,
                             Map<String, String> buildEnvironment) throws Exception {
        if (buildConcurrencyService.isCancelRequested(task.getTaskNo())) throw new BuildCancelledException();
        Path workDirectory = step.workingDirectory() == null || step.workingDirectory().isBlank()
                ? workspace.source()
                : buildWorkspaceService.resolveWithin(workspace.source(), step.workingDirectory());
        if (!Files.isDirectory(workDirectory)) throw new IllegalStateException("构建步骤目录不存在：" + step.workingDirectory());
        List<String> command = new ArrayList<>();
        switch (step.operationType()) {
            case "MAVEN_EXECUTE" -> command.add(resolveMavenExecutable(workspace.source()));
            case "NPM_INSTALL" -> { command.add(resolveBuildToolExecutable("npm")); command.add("install"); }
            case "NPM_RUN" -> { command.add(resolveBuildToolExecutable("npm")); command.add("run"); }
            case "PNPM_INSTALL" -> { command.add(resolveBuildToolExecutable("pnpm")); command.add("install"); }
            case "PNPM_RUN" -> { command.add(resolveBuildToolExecutable("pnpm")); command.add("run"); }
            default -> throw new IllegalStateException("构建步骤类型不受支持");
        }
        command.addAll(step.arguments());
        buildLogService.append(workspace.logFile(), "执行命令：" + String.join(" ", command));
        runProcess(task, workspace.logFile(), command, workDirectory, step.timeoutSeconds() == null ? totalTimeout : step.timeoutSeconds(), "执行步骤：" + step.stepName(), buildEnvironment);
    }

    /**
     * 构造构建步骤的 JDK 环境变量。
     * 快照未指定 JDK 时返回空环境，子进程继续继承服务进程的 JAVA_HOME，与改造前行为一致；
     * 指定 JDK 时把其 bin 目录写入 JAVA_HOME 与 PATH 头部，mvn、mvnw 和 node 均按该环境执行。
     */
    private Map<String, String> resolveBuildEnvironment(String jdkHome, Path logFile) throws IOException {
        if (jdkHome == null || jdkHome.isBlank()) {
            String inherited = System.getenv("JAVA_HOME");
            buildLogService.append(logFile, "构建 JDK：未指定，沿用服务进程 JAVA_HOME（"
                    + (inherited == null || inherited.isBlank() ? "未设置" : inherited) + "）");
            return Map.of();
        }
        // 快照中的路径在创建任务前已校验，这里仍复核一次，避免构建机 JDK 被卸载后报错不明确
        Path home = Path.of(jdkHome).toAbsolutePath().normalize();
        Path bin = home.resolve("bin");
        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
        if (!Files.isRegularFile(bin.resolve(windows ? "java.exe" : "java"))) {
            throw new IllegalStateException("构建 JDK 不可用：" + home + " 下不存在 bin 可执行文件，请在全局配置或构建配置中重新指定");
        }
        Map<String, String> environment = new HashMap<>();
        environment.put("JAVA_HOME", home.toString());
        String currentPath = System.getenv("PATH");
        environment.put("PATH", currentPath == null || currentPath.isBlank()
                ? bin.toString() : bin + java.io.File.pathSeparator + currentPath);
        buildLogService.append(logFile, "构建 JDK：" + home);
        return environment;
    }

    /**
     * Maven 构建优先使用仓库自带 Wrapper；未提供 Wrapper 时只允许使用服务进程 PATH 中的 mvn。
     * 不探测或拼接固定安装目录，避免构建执行依赖开发机路径。
     */
    private String resolveMavenExecutable(Path sourceRoot) {
        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
        Path wrapper = sourceRoot.resolve(windows ? "mvnw.cmd" : "mvnw");
        if (Files.isRegularFile(wrapper)) {
            if (!windows && !Files.isExecutable(wrapper)) {
                throw new IllegalStateException("仓库中的 Maven Wrapper 不可执行，请检查 mvnw 文件权限");
            }
            return wrapper.toString();
        }
        Path executable = findCommandOnPath("mvn", windows);
        if (executable != null) return executable.toString();
        throw new IllegalStateException("未找到 Maven 命令：请为运行 VerFlow 服务的账号配置 Maven bin 目录到 PATH，"
                + "或在仓库根目录提交 Maven Wrapper（mvnw/mvnw.cmd）；修改 PATH 后必须重启 IDEA 或 VerFlow 服务");
    }

    /** 解析 npm、pnpm 在当前服务进程 PATH 中的实际可执行文件，兼容 Windows 的 .cmd 扩展名。 */
    private String resolveBuildToolExecutable(String command) {
        boolean windows = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
        Path executable = findCommandOnPath(command, windows);
        if (executable != null) return executable.toString();
        throw new IllegalStateException("未找到 " + command + " 命令：请为运行 VerFlow 服务的账号配置该工具目录到 PATH，并重启 IDEA 或 VerFlow 服务");
    }

    /** 返回当前 JVM PATH 中可直接传给 ProcessBuilder 的绝对工具路径，避免 Windows 无法解析 .cmd 扩展名。 */
    private Path findCommandOnPath(String command, boolean windows) {
        String pathValue = System.getenv("PATH");
        if (pathValue == null || pathValue.isBlank()) return null;
        List<String> extensions = windows ? List.of(".exe", ".cmd", ".bat", "") : List.of("");
        for (String directory : pathValue.split(java.util.regex.Pattern.quote(java.io.File.pathSeparator))) {
            if (directory.isBlank()) continue;
            String normalizedDirectory = directory.replaceAll("^\"|\"$", "");
            for (String extension : extensions) {
                try {
                    Path candidate = Path.of(normalizedDirectory).resolve(command + extension);
                    if (Files.isRegularFile(candidate)) return candidate.toAbsolutePath().normalize();
                } catch (RuntimeException ignored) {
                    // PATH 中的无效条目不能阻断其他合法工具目录的解析。
                }
            }
        }
        return null;
    }
    /** 判断仓库地址是否为 HTTP 或 HTTPS 协议；内网部署平台常见仅提供 HTTP 访问。 */
    private boolean isHttpRepositoryUrl(String repositoryUrl) {
        return repositoryUrl != null && (repositoryUrl.startsWith("http://") || repositoryUrl.startsWith("https://"));
    }

    /** 为已保存凭证创建执行期临时认证材料，文件均由任务清理流程删除。 */
    private Map<String, String> createGitEnvironment(BuildTask task, BuildWorkspaceService.TaskWorkspace workspace) throws IOException {
        if (task.getGitCredentialId() == null) return Map.of("GIT_TERMINAL_PROMPT", "0");
        GitCredential credential = gitCredentialService.getRequiredEnabledCredential(task.getGitCredentialId());
        String secret = gitCredentialService.decryptSecret(credential); Map<String, String> environment = new HashMap<>(); environment.put("GIT_TERMINAL_PROMPT", "0");
        // 认证方式由仓库地址协议决定：HTTP(S) 使用用户名密码，SSH 使用私钥，凭证类型不再限制。
        if (isHttpRepositoryUrl(task.getRepositoryUrl())) {
            Path askPass = workspace.credential().resolve(System.getProperty("os.name").toLowerCase().contains("win") ? "git-askpass.cmd" : "git-askpass.sh");
            String script = System.getProperty("os.name").toLowerCase().contains("win")
                    ? "@echo off\r\necho %~1 | findstr /B /I \"Username\" >nul && (echo %VERFLOW_GIT_USERNAME%) || (echo %VERFLOW_GIT_SECRET%)\r\n"
                    : "#!/bin/sh\ncase \"$1\" in Username*) printf '%s\\n' \"$VERFLOW_GIT_USERNAME\" ;; *) printf '%s\\n' \"$VERFLOW_GIT_SECRET\" ;; esac\n";
            Files.writeString(askPass, script, StandardCharsets.UTF_8); askPass.toFile().setExecutable(true, true);
            environment.put("GIT_ASKPASS", askPass.toString()); environment.put("VERFLOW_GIT_USERNAME", credential.getLoginName()); environment.put("VERFLOW_GIT_SECRET", secret);
            return environment;
        }
        Path privateKey = workspace.credential().resolve("git-private-key");
        // Windows OpenSSH 对 PEM/OpenSSH 私钥的 BOM、CRLF 与缺失末尾换行兼容性较差，落盘前统一格式。
        String normalizedPrivateKey = normalizePrivateKeyForOpenSsh(secret);
        Files.writeString(privateKey, normalizedPrivateKey, StandardCharsets.US_ASCII);
        privateKey.toFile().setReadable(false, false); privateKey.toFile().setReadable(true, true); privateKey.toFile().setWritable(false, false); privateKey.toFile().setWritable(true, true);
        Path sshWrapper = workspace.credential().resolve(System.getProperty("os.name").toLowerCase().contains("win") ? "git-ssh.cmd" : "git-ssh.sh");
        String sshScript = System.getProperty("os.name").toLowerCase().contains("win") ? "@echo off\r\nssh -i \"%VERFLOW_GIT_PRIVATE_KEY%\" -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new %*\r\n" : "#!/bin/sh\nexec ssh -i \"$VERFLOW_GIT_PRIVATE_KEY\" -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new \"$@\"\n";
        Files.writeString(sshWrapper, sshScript, StandardCharsets.UTF_8); sshWrapper.toFile().setExecutable(true, true);
        environment.put("GIT_SSH", sshWrapper.toString()); environment.put("VERFLOW_GIT_PRIVATE_KEY", privateKey.toString()); return environment;
    }

    /** 规范化内存私钥的文本编码，避免 Windows OpenSSH 报 libcrypto 读取失败。 */
    private String normalizePrivateKeyForOpenSsh(String privateKey) {
        String normalized = privateKey.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n');
        return normalized.endsWith("\n") ? normalized : normalized + "\n";
    }
    private void runProcess(BuildTask task, Path logFile, List<String> command, Path directory, int timeoutSeconds, String title, Map<String, String> environment) throws Exception {
        long startedAtNanos = System.nanoTime();
        buildLogService.append(logFile, title + "，超时上限 " + timeoutSeconds + " 秒");
        ProcessBuilder builder = new ProcessBuilder(command); builder.directory(directory.toFile()); builder.redirectErrorStream(true);
        builder.environment().putAll(environment);
        AtomicLong lastOutputAtNanos = new AtomicLong(startedAtNanos);
        AtomicBoolean hasOutput = new AtomicBoolean(false);
        Process process = builder.start();
        Thread output = Thread.ofVirtual().start(() -> copyOutput(process, logFile, () -> {
            lastOutputAtNanos.set(System.nanoTime());
            hasOutput.set(true);
        }));
        long deadline = System.nanoTime() + Duration.ofSeconds(timeoutSeconds).toNanos();
        long lastHeartbeatAtNanos = startedAtNanos;
        while (process.isAlive()) {
            if (buildConcurrencyService.isCancelRequested(task.getTaskNo())) { stopProcess(process); throw new BuildCancelledException(); }
            if (System.nanoTime() >= deadline) { stopProcess(process); throw new BuildTimeoutException(title + "超过" + timeoutSeconds + "秒"); }
            long currentNanos = System.nanoTime();
            long lastOutputAt = lastOutputAtNanos.get();
            long intervalNanos = lastHeartbeatAtNanos == startedAtNanos
                    ? TimeUnit.SECONDS.toNanos(PROCESS_SILENCE_FIRST_SECONDS)
                    : TimeUnit.SECONDS.toNanos(PROCESS_SILENCE_HEARTBEAT_SECONDS);
            // 仅当真实进程输出已经静默足够久且距离上次进度提示达到间隔时补一条运行中提示，
            // 避免高频输出被提示刷屏，也让长时间无输出的依赖解析、编译阶段能看出任务仍在运行。
            if (currentNanos - lastOutputAt >= TimeUnit.SECONDS.toNanos(PROCESS_SILENCE_FIRST_SECONDS)
                    && currentNanos - lastHeartbeatAtNanos >= intervalNanos) {
                long silenceSeconds = Duration.ofNanos(currentNanos - lastOutputAt).toSeconds();
                String outputStatus = hasOutput.get() ? "最近进程输出在 " + silenceSeconds + " 秒前" : "尚未收到进程输出";
                buildLogService.append(logFile, title + " 仍在运行：已耗时 "
                        + Duration.ofNanos(currentNanos - startedAtNanos).toSeconds() + " 秒，" + outputStatus
                        + "，超时上限 " + timeoutSeconds + " 秒");
                lastHeartbeatAtNanos = currentNanos;
            }
            Thread.sleep(200);
        }
        output.join(3000); int exit = process.exitValue();
        long durationSeconds = Duration.ofNanos(System.nanoTime() - startedAtNanos).toSeconds();
        buildLogService.append(logFile, title + "结束，退出码=" + exit + "，耗时 " + durationSeconds + " 秒");
        if (exit != 0) throw new IllegalStateException(title + "失败，退出码=" + exit);
    }
    private String runForOutput(BuildTask task, Path logFile, List<String> command, Path directory, int timeoutSeconds) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(command); builder.directory(directory.toFile()); builder.redirectErrorStream(true); Process process = builder.start();
        String output; try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) { output = reader.lines().reduce("", (a, b) -> a + b + "\n"); }
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) { stopProcess(process); throw new BuildTimeoutException("读取 Git 提交信息超时"); }
        if (process.exitValue() != 0) throw new IllegalStateException("读取 Git 提交信息失败"); return output;
    }
    private void copyOutput(Process process, Path logFile, Runnable onOutput) { try (var reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) { String line; while ((line = reader.readLine()) != null) { onOutput.run(); buildLogService.append(logFile, line); } } catch (IOException exception) { LOGGER.warn("读取构建进程输出失败", exception); } }
    private void stopProcess(Process process) { process.descendants().forEach(ProcessHandle::destroyForcibly); process.destroyForcibly(); }
    private void finish(BuildTask task, String status, String reason) { task.setStatus(status); task.setFailureReason(reason); task.setEndTime(LocalDateTime.now()); task.setDurationSeconds(task.getStartTime() == null ? null : (int) ChronoUnit.SECONDS.between(task.getStartTime(), task.getEndTime())); buildTaskMapper.updateById(task); publishBuildMessage(task, status); }

    /**
     * 投递打包终态的站内消息。成功与失败（含超时）各发一条，取消不发，避免产生没有处理价值的噪音。
     * 幂等键为 build:{任务号}:{状态}，收敛重试或多实例重复执行都只留一条；
     * 消息投递失败只记 WARN，不影响已经写入的任务终态。
     */
    private void publishBuildMessage(BuildTask task, String status) {
        MessageType type;
        if ("成功".equals(status)) {
            type = MessageType.BUILD_SUCCESS;
        } else if ("失败".equals(status) || "超时".equals(status)) {
            type = MessageType.BUILD_FAILED;
        } else {
            return;
        }
        try {
            messageDispatcher.publishAfterCommit(MessageCommand.builder()
                    .type(type)
                    .dedupKey(type.getDedupPrefix() + ":" + task.getTaskNo() + ":" + status)
                    .businessId(task.getApplicationId())
                    .businessNo(task.getTaskNo())
                    .creatorUserId(task.getCreateUserId())
                    .applicationId(task.getApplicationId())
                    .applicationName(task.getApplicationName())
                    .environmentName(task.getEnvironmentName())
                    .durationSeconds(task.getDurationSeconds())
                    .failureSummary(task.getFailureReason())
                    .build());
        } catch (Exception exception) {
            LOGGER.warn("投递打包终态消息失败 taskNo={} status={}", task.getTaskNo(), status, exception);
        }
    }
    private void fail(BuildTask task, String reason) { finish(task, "失败", reason); }
    private void appendSafely(BuildWorkspaceService.TaskWorkspace workspace, String content) { if (workspace != null) try { buildLogService.append(workspace.logFile(), content); } catch (IOException ignored) { LOGGER.warn("写入构建日志失败"); } }
    private String conciseReason(Exception exception) { String message = exception.getMessage(); return message == null || message.isBlank() ? "构建执行异常，请查看日志" : message.substring(0, Math.min(500, message.length())); }
    private static final class BuildCancelledException extends Exception { }
    private static final class BuildTimeoutException extends Exception { private BuildTimeoutException(String message) { super(message); } }
}
