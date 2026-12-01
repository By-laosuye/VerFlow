package com.laosuye.verflow.modules.release.service;

import com.laosuye.verflow.modules.build.service.BuildWorkspaceService;
import com.laosuye.verflow.modules.delivery.entity.GitCredential;
import com.laosuye.verflow.modules.delivery.service.GitCredentialService;
import com.laosuye.verflow.modules.release.dto.GitCommitInfoResponse;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 分支最新提交查询服务。
 * 仅通过受控目录内的 Git 命令读取分支头部提交,凭证只在执行期临时落盘并随目录删除;
 * 不克隆到业务代码目录,不执行用户提供的任意命令。
 *
 * @author laosuye
 */
@Service
public class GitCommitInspectService {

    private static final Logger LOGGER = LoggerFactory.getLogger(GitCommitInspectService.class);
    /** 受控目录下的临时检查目录,与构建工作区同级。 */
    private static final String INSPECT_DIRECTORY = "releases/git-inspect";
    /** 分支名白名单,与发布申请保存校验保持一致,避免命令参数注入。 */
    private static final Pattern SAFE_BRANCH_NAME = Pattern.compile("^[A-Za-z0-9._/-]{1,255}$");
    /** 本地临时引用,固定名称避免依赖远端分支刷新行为。 */
    private static final String LOCAL_REF = "refs/heads/verflow-inspect";
    private static final int INIT_TIMEOUT_SECONDS = 30;
    private static final int FETCH_TIMEOUT_SECONDS = 60;
    private static final int LOG_TIMEOUT_SECONDS = 30;
    private static final String FIELD_SEPARATOR = "\u001f";

    @Autowired
    private GitCredentialService gitCredentialService;

    @Autowired
    private BuildWorkspaceService buildWorkspaceService;

    /**
     * 读取指定分支最新一次提交信息。
     *
     * @param buildConfigId 构建配置主键,用于安全审计日志关联
     * @param repositoryUrl 构建配置中已校验的 Git 仓库地址
     * @param gitCredentialId 构建配置中已校验的 Git 凭证主键,公开仓库可为空
     * @param branchName 分支名称,必须命中白名单校验
     * @return 分支最新提交信息
     */
    public GitCommitInfoResponse inspect(Long buildConfigId, String repositoryUrl, Long gitCredentialId, String branchName) {
        if (buildConfigId == null || repositoryUrl == null || repositoryUrl.isBlank()) {
            throw new IllegalArgumentException("构建配置缺少有效的 Git 仓库地址");
        }
        String branch = branchName == null ? null : branchName.trim();
        if (branch == null || !SAFE_BRANCH_NAME.matcher(branch).matches()) {
            throw new IllegalArgumentException("分支名称不合法,请从远程分支列表中选择");
        }
        Path inspectRoot = buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(), INSPECT_DIRECTORY);
        Path inspectDirectory = inspectRoot.resolve(UUID.randomUUID().toString().replace("-", ""));
        Path repositoryDirectory = inspectDirectory.resolve("repository");
        Path credentialDirectory = inspectDirectory.resolve("credential");
        try {
            Files.createDirectories(credentialDirectory);
            runGit(List.of("git", "init", "--bare", repositoryDirectory.toString()), inspectDirectory, Map.of(),
                    INIT_TIMEOUT_SECONDS);
            String fetched = runGit(List.of("git", "--git-dir", repositoryDirectory.toString(), "fetch", "--depth", "1",
                    "--no-tags", repositoryUrl, "+refs/heads/" + branch + ":" + LOCAL_REF),
                    inspectDirectory, createGitEnvironment(repositoryUrl, gitCredentialId, credentialDirectory), FETCH_TIMEOUT_SECONDS);
            String output = runGit(List.of("git", "--git-dir", repositoryDirectory.toString(), "log", "-1",
                    "--pretty=format:%H" + FIELD_SEPARATOR + "%s" + FIELD_SEPARATOR + "%an" + FIELD_SEPARATOR + "%aI",
                    LOCAL_REF), inspectDirectory, Map.of(), LOG_TIMEOUT_SECONDS);
            LOGGER.info("读取分支最新提交 buildConfigId={} branch={} fetchOutputLines={}", buildConfigId, branch,
                    countLines(fetched));
            return parseCommit(output);
        } catch (IOException exception) {
            LOGGER.warn("准备分支提交查询目录失败 buildConfigId={} branch={}", buildConfigId, branch, exception);
            throw new IllegalStateException("读取分支提交信息失败,请检查构建工作区配置", exception);
        } finally {
            deleteQuietly(inspectDirectory);
        }
    }

    /** 解析 git log 输出的提交字段,空结果视为远程分支不存在。 */
    private GitCommitInfoResponse parseCommit(String output) {
        String[] fields = output.trim().split(FIELD_SEPARATOR, -1);
        if (fields.length < 4 || fields[0].isBlank()) {
            throw new IllegalArgumentException("未读取到该分支的提交信息,请确认分支已推送到远程仓库");
        }
        String commitId = fields[0].trim();
        String shortCommitId = commitId.length() > 12 ? commitId.substring(0, 12) : commitId;
        return new GitCommitInfoResponse(commitId, shortCommitId, fields[1].trim(), fields[2].trim(),
                fields[3].trim(), toDisplayTime(fields[3].trim()));
    }

    /** 将提交时间转换为界面展示文本,解析失败时保留原始文本。 */
    private String toDisplayTime(String commitTime) {
        try {
            return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").format(OffsetDateTime.parse(commitTime));
        } catch (DateTimeParseException exception) {
            return commitTime;
        }
    }

    /** 执行受控 Git 命令,超时或失败时抛出面向用户的提示,输出只记录行数避免泄露仓库地址。 */
    private String runGit(List<String> command, Path workingDirectory, Map<String, String> environment,
            int timeoutSeconds) throws IOException {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(workingDirectory.toFile());
        builder.redirectErrorStream(true);
        builder.environment().putAll(environment);
        Process process = builder.start();
        String output;
        try (InputStream inputStream = process.getInputStream();
                ByteArrayOutputStream buffer = new ByteArrayOutputStream()) {
            inputStream.transferTo(buffer);
            output = buffer.toString(StandardCharsets.UTF_8);
        }
        try {
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalArgumentException("读取分支提交信息超时,请稍后重试");
            }
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IllegalStateException("读取分支提交信息被中断", exception);
        }
        if (process.exitValue() != 0) {
            LOGGER.warn("Git 命令执行失败 exitCode={} outputLines={}", process.exitValue(), countLines(output));
            throw new IllegalArgumentException("读取分支提交信息失败,请检查仓库地址和凭证权限");
        }
        return output;
    }

    /** 组合 Git 认证环境:HTTP(S) 使用临时 askpass 脚本,SSH 使用临时私钥包装脚本。 */
    private Map<String, String> createGitEnvironment(String repositoryUrl, Long gitCredentialId, Path credentialDirectory)
            throws IOException {
        Map<String, String> environment = new HashMap<>();
        environment.put("GIT_TERMINAL_PROMPT", "0");
        if (gitCredentialId == null) return environment;
        GitCredential credential = gitCredentialService.getRequiredEnabledCredential(gitCredentialId);
        String secret = gitCredentialService.decryptSecret(credential);
        boolean windows = isWindows();
        if (isHttpRepositoryUrl(repositoryUrl)) {
            Path askPass = credentialDirectory.resolve(windows ? "git-askpass.cmd" : "git-askpass.sh");
            String script = windows
                    ? "@echo off\r\necho %~1 | findstr /B /I \"Username\" >nul && (echo %VERFLOW_GIT_USERNAME%) || (echo %VERFLOW_GIT_SECRET%)\r\n"
                    : "#!/bin/sh\ncase \"$1\" in Username*) printf '%s\\n' \"$VERFLOW_GIT_USERNAME\" ;; *) printf '%s\\n' \"$VERFLOW_GIT_SECRET\" ;; esac\n";
            Files.writeString(askPass, script, StandardCharsets.UTF_8);
            askPass.toFile().setExecutable(true, true);
            environment.put("GIT_ASKPASS", askPass.toString());
            environment.put("VERFLOW_GIT_USERNAME", credential.getLoginName());
            environment.put("VERFLOW_GIT_SECRET", secret);
            return environment;
        }
        Path privateKey = credentialDirectory.resolve("git-private-key");
        Files.writeString(privateKey, normalizePrivateKey(secret), StandardCharsets.US_ASCII);
        Path sshWrapper = credentialDirectory.resolve(windows ? "git-ssh.cmd" : "git-ssh.sh");
        String sshScript = windows
                ? "@echo off\r\nssh -i \"%VERFLOW_GIT_PRIVATE_KEY%\" -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new %*\r\n"
                : "#!/bin/sh\nexec ssh -i \"$VERFLOW_GIT_PRIVATE_KEY\" -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new \"$@\"\n";
        Files.writeString(sshWrapper, sshScript, StandardCharsets.UTF_8);
        sshWrapper.toFile().setExecutable(true, true);
        environment.put("GIT_SSH", sshWrapper.toString());
        environment.put("VERFLOW_GIT_PRIVATE_KEY", privateKey.toString());
        return environment;
    }

    /** 规范化私钥文本编码,避免 Windows OpenSSH 读取失败。 */
    private String normalizePrivateKey(String privateKey) {
        String normalized = privateKey.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n');
        return normalized.endsWith("\n") ? normalized : normalized + "\n";
    }

    /** 判断仓库地址是否为 HTTP 或 HTTPS 协议。 */
    private boolean isHttpRepositoryUrl(String repositoryUrl) {
        return repositoryUrl != null && (repositoryUrl.startsWith("http://") || repositoryUrl.startsWith("https://"));
    }

    private boolean isWindows() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
    }

    /** 统计命令输出行数,用于日志脱敏。 */
    private int countLines(String output) {
        if (output == null || output.isBlank()) return 0;
        return output.split("\\R").length;
    }

    /** 删除临时检查目录,失败只记录告警,不影响主流程。 */
    private void deleteQuietly(Path path) {
        if (path == null) return;
        try {
            buildWorkspaceService.deleteRecursively(path);
        } catch (IOException exception) {
            LOGGER.warn("清理分支提交查询目录失败 path={}", path, exception);
        }
    }
}
