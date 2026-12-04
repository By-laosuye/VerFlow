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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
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
    /** 提交标识白名单,基点来自数据库,仍需校验后再拼入 Git 参数。 */
    private static final Pattern SAFE_COMMIT_ID = Pattern.compile("^[0-9a-fA-F]{7,64}$");
    /** 本地临时引用,固定名称避免依赖远端分支刷新行为。 */
    private static final String LOCAL_REF = "refs/heads/verflow-inspect";
    private static final int INIT_TIMEOUT_SECONDS = 30;
    private static final int FETCH_TIMEOUT_SECONDS = 60;
    private static final int LOG_TIMEOUT_SECONDS = 30;
    /** 范围查询的浅拉取深度,需覆盖两次发布之间的提交量。 */
    private static final int RANGE_FETCH_DEPTH = 200;
    /** 单个提交最多记录的文件数,防止异常巨型提交撑大内存。 */
    private static final int MAX_FILES_PER_COMMIT = 200;
    /** 范围查询默认最大提交数。 */
    public static final int DEFAULT_MAX_COMMITS = 50;
    private static final String FIELD_SEPARATOR = "\u001f";
    /** 分支上下文缓存有效期：只用于同一轮页面选择中的两次调用复用，不追求跨页长期命中。 */
    private static final long BRANCH_CACHE_TTL_MILLIS = 30_000;
    /** 缓存条数上限，避免不同构建配置与分支堆积占用内存。 */
    private static final int BRANCH_CACHE_MAX_ENTRIES = 32;
    /** 分支上下文缓存，键为「构建配置:分支:基点:条数」。 */
    private final Map<String, CachedBranchInspect> branchCache = new ConcurrentHashMap<>();

    /** 缓存条目，带写入时间用于过期判断。 */
    private record CachedBranchInspect(BranchInspectResult result, long createdAt) {
    }

    @Autowired
    private GitCredentialService gitCredentialService;

    @Autowired
    private BuildWorkspaceService buildWorkspaceService;

    /**
     * 读取分支上下文：一次拉取同时得到最新提交与提交范围。
     *
     * 在线打包页面既要最新提交确认发布内容，又要提交范围生成发布说明；
     * 两份数据来自同一次仓库拉取，不再为它们各拉一遍历史。
     * 结果按「构建配置 + 分支 + 基点 + 条数」短暂缓存，
     * 同一轮选择里随后到达的草稿生请求可直接复用这次拉取结果。
     *
     * @param buildConfigId 构建配置主键,用于安全审计日志关联
     * @param repositoryUrl 构建配置中已校验的 Git 仓库地址
     * @param gitCredentialId 构建配置中已校验的 Git 凭证主键,公开仓库可为空
     * @param branchName 分支名称,必须命中白名单校验
     * @param baseCommitId 上一次成功发布的提交标识,可为空
     * @param maxCommits 退化时最多读取的提交数
     * @return 最新提交与提交范围
     */
    public BranchInspectResult inspectBranch(Long buildConfigId, String repositoryUrl, Long gitCredentialId,
            String branchName, String baseCommitId, int maxCommits) {
        if (buildConfigId == null || repositoryUrl == null || repositoryUrl.isBlank()) {
            throw new IllegalArgumentException("构建配置缺少有效的 Git 仓库地址");
        }
        String branch = normalizeBranch(branchName);
        int limit = maxCommits <= 0 ? DEFAULT_MAX_COMMITS : Math.min(maxCommits, DEFAULT_MAX_COMMITS);
        String base = normalizeCommitId(baseCommitId);
        String cacheKey = buildConfigId + ":" + branch + ":" + base + ":" + limit;
        BranchInspectResult cached = readCache(cacheKey);
        if (cached != null) {
            LOGGER.info("复用分支上下文缓存 buildConfigId={} branch={}", buildConfigId, branch);
            return cached;
        }
        Path inspectRoot = buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(),
                INSPECT_DIRECTORY);
        Path inspectDirectory = inspectRoot.resolve(UUID.randomUUID().toString().replace("-", ""));
        Path repositoryDirectory = inspectDirectory.resolve("repository");
        Path credentialDirectory = inspectDirectory.resolve("credential");
        try {
            Files.createDirectories(credentialDirectory);
            runGit(List.of("git", "init", "--bare", repositoryDirectory.toString()), inspectDirectory, Map.of(),
                    INIT_TIMEOUT_SECONDS);
            fetchBranch(repositoryDirectory, repositoryUrl, gitCredentialId, credentialDirectory, inspectDirectory,
                    branch, RANGE_FETCH_DEPTH);
            String headOutput = runGit(List.of("git", "--git-dir", repositoryDirectory.toString(), "log", "-1",
                    "--pretty=format:%H" + FIELD_SEPARATOR + "%s" + FIELD_SEPARATOR + "%an" + FIELD_SEPARATOR + "%aI",
                    LOCAL_REF), inspectDirectory, Map.of(), LOG_TIMEOUT_SECONDS);
            GitCommitInfoResponse commit = parseCommit(headOutput);
            boolean baseResolved = base != null && commitExists(repositoryDirectory, base, inspectDirectory);
            List<GitCommitRange.Commit> commits;
            String warning = null;
            if (baseResolved) {
                commits = parseCommits(runGit(List.of("git", "-c", "diff.renames=false", "--git-dir",
                        repositoryDirectory.toString(), "log", "--name-only",
                        "--pretty=format:%H" + FIELD_SEPARATOR + "%s" + FIELD_SEPARATOR + "%an" + FIELD_SEPARATOR
                                + "%aI",
                        base + ".." + LOCAL_REF), inspectDirectory, Map.of(), LOG_TIMEOUT_SECONDS));
                if (commits.isEmpty()) {
                    warning = "自上一次成功发布以来没有新的提交，发布内容请手工确认";
                }
            } else {
                commits = parseCommits(runGit(List.of("git", "-c", "diff.renames=false", "--git-dir",
                        repositoryDirectory.toString(), "log", "--name-only", "-n",
                        String.valueOf(limit), "--pretty=format:%H" + FIELD_SEPARATOR + "%s" + FIELD_SEPARATOR
                                + "%an" + FIELD_SEPARATOR + "%aI",
                        LOCAL_REF), inspectDirectory, Map.of(), LOG_TIMEOUT_SECONDS));
                warning = baseCommitId == null || baseCommitId.isBlank()
                        ? "未找到可比较的上一次成功发布记录，已按最近 " + commits.size() + " 条提交生成，请人工核对"
                        : "上一次成功发布的提交已不在可拉取的历史范围内，已按最近 " + commits.size() + " 条提交生成，请人工核对";
            }
            LOGGER.info("读取分支上下文 buildConfigId={} branch={} baseResolved={} commits={}", buildConfigId, branch,
                    baseResolved, commits.size());
            BranchInspectResult result = new BranchInspectResult(commit,
                    new GitCommitRange(commits, collectChangedFiles(commits), base, baseResolved, warning));
            writeCache(cacheKey, result);
            return result;
        } catch (IOException exception) {
            LOGGER.warn("准备分支上下文查询目录失败 buildConfigId={} branch={}", buildConfigId, branch, exception);
            throw new IllegalStateException("读取分支上下文失败,请检查构建工作区配置", exception);
        } finally {
            deleteQuietly(inspectDirectory);
        }
    }

    /**
     * 只取提交范围，供发布说明生成使用。
     * 与 {@link #inspectBranch} 共用缓存：若页面刚查过同一个分支，这里不再访问远端仓库。
     */
    public GitCommitRange inspectRange(Long buildConfigId, String repositoryUrl, Long gitCredentialId,
            String branchName, String baseCommitId, int maxCommits) {
        return inspectBranch(buildConfigId, repositoryUrl, gitCredentialId, branchName, baseCommitId, maxCommits)
                .range();
    }

    /** 读取未过期的分支上下文缓存；不存在或已过期返回 null。 */
    private BranchInspectResult readCache(String cacheKey) {
        CachedBranchInspect cached = branchCache.get(cacheKey);
        if (cached == null) return null;
        if (System.currentTimeMillis() - cached.createdAt() > BRANCH_CACHE_TTL_MILLIS) {
            branchCache.remove(cacheKey);
            return null;
        }
        return cached.result();
    }

    /** 写入分支上下文缓存；先清理过期项，仍然超限时整片清空，保证容量有界。 */
    private void writeCache(String cacheKey, BranchInspectResult result) {
        long now = System.currentTimeMillis();
        branchCache.entrySet().removeIf(entry -> now - entry.getValue().createdAt() > BRANCH_CACHE_TTL_MILLIS);
        if (branchCache.size() >= BRANCH_CACHE_MAX_ENTRIES) {
            branchCache.clear();
        }
        branchCache.put(cacheKey, new CachedBranchInspect(result, now));
    }

    /**
     * 浅拉取分支历史；只取提交与目录树，不下载文件内容。
     *
     * 查询最新提交只需要一条 commit 记录，若不限制对象类型，Git 会把该提交对应的
     * 整棵目录树与全部文件内容一起传下来（等同扒一次代码快照），大仓库单次要数秒；
     * 加上 --filter=blob:none 后只传提交与树，日志读取仍可用。
     * 部分克隆依赖服务端能力，老版本 Git 服务不支持时回退为普通浅拉取。
     *
     * @param depth 拉取深度，查最新提交用 1，查提交范围用 RANGE_FETCH_DEPTH
     */
    private String fetchBranch(Path repositoryDirectory, String repositoryUrl, Long gitCredentialId,
            Path credentialDirectory, Path inspectDirectory, String branch, int depth) throws IOException {
        Map<String, String> environment = createGitEnvironment(repositoryUrl, gitCredentialId, credentialDirectory);
        List<String> baseCommand = List.of("git", "--git-dir", repositoryDirectory.toString(), "fetch", "--depth",
                String.valueOf(depth), "--no-tags");
        List<String> target = List.of(repositoryUrl, "+refs/heads/" + branch + ":" + LOCAL_REF);
        List<String> filtered = new ArrayList<>(baseCommand);
        filtered.add("--filter=blob:none");
        filtered.addAll(target);
        try {
            return runGit(filtered, inspectDirectory, environment, FETCH_TIMEOUT_SECONDS);
        } catch (IllegalArgumentException exception) {
            List<String> fallback = new ArrayList<>(baseCommand);
            fallback.addAll(target);
            return runGit(fallback, inspectDirectory, environment, FETCH_TIMEOUT_SECONDS);
        }
    }

    /** 判断提交对象是否存在于本次拉取的历史中，用于确认基点可用。 */
    private boolean commitExists(Path repositoryDirectory, String commitId, Path workingDirectory) {
        try {
            ProcessBuilder builder = new ProcessBuilder("git", "--git-dir", repositoryDirectory.toString(),
                    "cat-file", "-e", commitId + "^{commit}");
            builder.directory(workingDirectory.toFile());
            builder.redirectErrorStream(true);
            builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            Process process = builder.start();
            if (!process.waitFor(LOG_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException exception) {
            return false;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    /** 解析带文件列表的 git log 输出，以字段分隔符识别新提交起始行。 */
    private List<GitCommitRange.Commit> parseCommits(String output) {
        List<GitCommitRange.Commit> commits = new ArrayList<>();
        if (output == null || output.isBlank()) return commits;
        String[] currentFields = null;
        List<String> currentFiles = new ArrayList<>();
        for (String line : output.split("\\R")) {
            if (line.contains(FIELD_SEPARATOR)) {
                if (currentFields != null) commits.add(buildRangeCommit(currentFields, currentFiles));
                currentFields = line.split(FIELD_SEPARATOR, -1);
                currentFiles = new ArrayList<>();
            } else if (!line.isBlank() && currentFields != null) {
                currentFiles.add(line.trim());
            }
        }
        if (currentFields != null) commits.add(buildRangeCommit(currentFields, currentFiles));
        return commits;
    }

    /** 组装单条范围提交，文件数超过上限时只保留前若干条，画像判断不受影响。 */
    private GitCommitRange.Commit buildRangeCommit(String[] fields, List<String> files) {
        String commitId = fields[0].trim();
        String shortCommitId = commitId.length() > 12 ? commitId.substring(0, 12) : commitId;
        String message = fields.length > 1 ? fields[1].trim() : "";
        String author = fields.length > 2 ? fields[2].trim() : "";
        String commitTime = fields.length > 3 ? fields[3].trim() : "";
        List<String> limited = files.size() > MAX_FILES_PER_COMMIT
                ? List.copyOf(files.subList(0, MAX_FILES_PER_COMMIT)) : List.copyOf(files);
        return new GitCommitRange.Commit(commitId, shortCommitId, message, author, commitTime,
                toDisplayTime(commitTime), limited);
    }

    /** 汇总范围内所有提交涉及的文件路径，保持首次出现顺序。 */
    private Set<String> collectChangedFiles(List<GitCommitRange.Commit> commits) {
        Set<String> files = new LinkedHashSet<>();
        for (GitCommitRange.Commit commit : commits) {
            files.addAll(commit.files());
        }
        return files;
    }

    /** 校验并规范化提交标识，非法值视为未提供，避免拼入 Git 参数。 */
    private String normalizeCommitId(String commitId) {
        if (commitId == null || commitId.isBlank()) return null;
        String normalized = commitId.trim();
        return SAFE_COMMIT_ID.matcher(normalized).matches() ? normalized : null;
    }

    /** 校验并规范化分支名称。 */
    private String normalizeBranch(String branchName) {
        String branch = branchName == null ? null : branchName.trim();
        if (branch == null || !SAFE_BRANCH_NAME.matcher(branch).matches()) {
            throw new IllegalArgumentException("分支名称不合法,请从远程分支列表中选择");
        }
        return branch;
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
