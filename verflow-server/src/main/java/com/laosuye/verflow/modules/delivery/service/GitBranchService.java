package com.laosuye.verflow.modules.delivery.service;

import com.laosuye.verflow.modules.build.service.BuildWorkspaceService;
import com.laosuye.verflow.modules.delivery.dto.GitBranchQueryRequest;
import com.laosuye.verflow.modules.delivery.dto.GitBranchQueryResponse;
import com.laosuye.verflow.modules.delivery.entity.GitCredential;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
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
 * Git 远程分支查询服务。
 * HTTP(S) 仓库直接实现 Git smart HTTP 的 refs 响应解析,不创建工作目录;
 * SSH 仓库复用本机 git ls-remote 与临时私钥包装,与分支提交查询保持一致,
 * 避免 MINA SSHD 无法解析 ed25519 等 OpenSSH 新格式私钥导致分支读取失败。
 *
 * @author laosuye
 */
@Service
public class GitBranchService {

    private static final Logger LOGGER = LoggerFactory.getLogger(GitBranchService.class);
    /** 建立连接的超时时间,内网 Git 服务正常在数秒内完成握手。 */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    /** 读取 refs 的整体超时时间,大仓库首次计算 refs 可能较慢。 */
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(30);
    /** 分支数量上限,避免超大仓库一次返回过多选项。 */
    private static final int MAX_BRANCH_COUNT = 500;
    /** 受控目录下的临时检查目录,与分支提交查询共用同一父目录。 */
    private static final String INSPECT_DIRECTORY = "releases/git-inspect";
    /** git 命令超时时间,与提交查询的抓取超时保持同一量级。 */
    private static final int COMMAND_TIMEOUT_SECONDS = 60;
    /** 兼容公司内网 GitLab 等仅提供 HTTP 的部署环境,同时保留 HTTPS 校验。 */
    private static final Pattern HTTP_REPOSITORY_PATTERN = Pattern.compile("^https?://[^\\s\\r\\n]+(?:\\.git)?$");
    private static final Pattern SSH_URI_PATTERN = Pattern.compile("^ssh://[^\\s@/]+@[^\\s/:]+(?::[0-9]{1,5})?/[A-Za-z0-9._/-]+(?:\\.git)?$");
    private static final Pattern SSH_SCP_PATTERN = Pattern.compile("^([^@\\s]+)@([^:\\s]+):([A-Za-z0-9._/-]+(?:\\.git)?)$");

    @Autowired
    private GitCredentialService gitCredentialService;

    /** 受控目录服务,提供全局构建根目录与安全的递归清理。 */
    @Autowired
    private BuildWorkspaceService buildWorkspaceService;

    /** 查询远程仓库所有 heads 分支；凭证仅在方法调用期短暂解密。 */
    public GitBranchQueryResponse listBranches(GitBranchQueryRequest request) {
        String repositoryUrl = request.repositoryUrl().trim();
        validateRepositoryUrl(repositoryUrl);
        if (request.gitCredentialId() == null) {
            if (!isHttpRepositoryUrl(repositoryUrl)) {
                throw new IllegalArgumentException("SSH Git仓库必须选择凭证后才能读取分支");
            }
            return new GitBranchQueryResponse(readHttpHeads(repositoryUrl, null, null));
        }
        GitCredential credential = gitCredentialService.getRequiredEnabledCredential(request.gitCredentialId());
        String secret = gitCredentialService.decryptSecret(credential);
        // 连接通道由仓库地址协议决定,不再限制凭证类型：HTTP(S) 走 Basic 认证,SSH 走私钥认证。
        if (isHttpRepositoryUrl(repositoryUrl)) {
            return new GitBranchQueryResponse(readHttpHeads(repositoryUrl, credential.getLoginName(), secret));
        }
        return new GitBranchQueryResponse(readSshHeads(repositoryUrl, secret));
    }

    /** 读取 HTTP/HTTPS Git smart HTTP 协议的 refs 响应。 */
    private List<String> readHttpHeads(String repositoryUrl, String loginName, String password) {
        try {
            URI uri = URI.create(repositoryUrl + (repositoryUrl.endsWith("/") ? "" : "/") + "info/refs?service=git-upload-pack");
            HttpRequest.Builder requestBuilder = HttpRequest.newBuilder(uri)
                    .timeout(REQUEST_TIMEOUT)
                    .GET()
                    .header("Git-Protocol", "version=0");
            if (loginName != null) {
                String basicAuth = Base64.getEncoder().encodeToString((loginName + ":" + password).getBytes(StandardCharsets.UTF_8));
                requestBuilder.header("Authorization", "Basic " + basicAuth);
            }
            HttpClient client = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).followRedirects(HttpClient.Redirect.NORMAL).build();
            HttpResponse<byte[]> response = client.send(requestBuilder.build(), HttpResponse.BodyHandlers.ofByteArray());
            byte[] body = response.body() == null ? new byte[0] : response.body();
            LOGGER.info("读取HTTP Git远程分支 status={} bodyBytes={}", response.statusCode(), body.length);
            if (response.statusCode() < 200 || response.statusCode() >= 400) {
                throw new IllegalArgumentException("Git服务拒绝读取远程分支(HTTP " + response.statusCode() + ")，请检查仓库地址和凭证");
            }
            if (body.length > 0 && body[0] == '<') {
                // 未认证时部分服务会返回登录页面而非 Git 协议响应,直接解析会得到空分支列表
                throw new IllegalArgumentException("Git服务返回了网页响应，请检查仓库地址是否为 Git 仓库、凭证是否有效");
            }
            return parseHeadBranches(body);
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (Exception exception) {
            LOGGER.warn("读取HTTP Git远程分支失败 repositoryHost={}", hostOf(repositoryUrl), exception);
            throw new IllegalArgumentException("读取Git远程分支失败：" + conciseReason(exception), exception);
        }
    }

    /**
     * 通过本机 git ls-remote 读取 SSH 仓库分支。
     * 私钥只写入受控临时目录并在调用结束后删除,命令参数与分支名均来自已校验的构建配置。
     */
    private List<String> readSshHeads(String repositoryUrl, String privateKey) {
        Path directory = null;
        try {
            Path root = buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(), INSPECT_DIRECTORY);
            directory = root.resolve(UUID.randomUUID().toString().replace("-", ""));
            Files.createDirectories(directory);
            Path keyFile = directory.resolve("git-private-key");
            Files.writeString(keyFile, normalizePrivateKey(privateKey), StandardCharsets.US_ASCII);
            boolean windows = isWindows();
            Path sshWrapper = directory.resolve(windows ? "git-ssh.cmd" : "git-ssh.sh");
            String sshScript = windows
                    ? "@echo off\r\nssh -i \"%VERFLOW_GIT_PRIVATE_KEY%\" -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new %*\r\n"
                    : "#!/bin/sh\nexec ssh -i \"$VERFLOW_GIT_PRIVATE_KEY\" -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new \"$@\"\n";
            Files.writeString(sshWrapper, sshScript, StandardCharsets.UTF_8);
            sshWrapper.toFile().setExecutable(true, true);
            Map<String, String> environment = new HashMap<>();
            environment.put("GIT_TERMINAL_PROMPT", "0");
            environment.put("GIT_SSH", sshWrapper.toString());
            environment.put("VERFLOW_GIT_PRIVATE_KEY", keyFile.toString());
            String output = runGit(List.of("git", "ls-remote", "--heads", repositoryUrl), directory, environment,
                    COMMAND_TIMEOUT_SECONDS);
            return parseLsRemoteBranches(output);
        } catch (IllegalArgumentException exception) {
            throw exception;
        } catch (Exception exception) {
            LOGGER.warn("读取SSH Git远程分支失败 repositoryHost={}", hostOf(repositoryUrl), exception);
            throw new IllegalArgumentException("读取Git远程分支失败：" + conciseReason(exception), exception);
        } finally {
            deleteQuietly(directory);
        }
    }

    /** 解析 Git pkt-line 响应，仅提取 refs/heads 下的分支名。 */
    private List<String> parseHeadBranches(byte[] content) {
        List<String> branches = new ArrayList<>();
        int offset = 0;
        while (offset + 4 <= content.length) {
            String lengthText = new String(content, offset, 4, StandardCharsets.US_ASCII);
            int packetLength;
            try {
                packetLength = Integer.parseInt(lengthText, 16);
            } catch (NumberFormatException exception) {
                break;
            }
            offset += 4;
            if (packetLength == 0) {
                continue;
            }
            int payloadLength = packetLength - 4;
            if (payloadLength < 0 || offset + payloadLength > content.length) {
                break;
            }
            String payload = new String(content, offset, payloadLength, StandardCharsets.UTF_8);
            offset += payloadLength;
            int refStart = payload.indexOf("refs/heads/");
            if (refStart < 0) {
                continue;
            }
            String branch = payload.substring(refStart + "refs/heads/".length()).replaceAll("[\\u0000\\r\\n].*$", "");
            if (!branch.isBlank() && branches.size() < MAX_BRANCH_COUNT) {
                branches.add(branch);
            }
        }
        return distinctBranches(branches);
    }

    /** 解析 git ls-remote --heads 输出，每行形如 "<提交> refs/heads/<分支>"。 */
    private List<String> parseLsRemoteBranches(String output) {
        List<String> branches = new ArrayList<>();
        for (String line : output.split("\\R")) {
            int marker = line.indexOf("refs/heads/");
            if (marker < 0) continue;
            String branch = line.substring(marker + "refs/heads/".length()).trim();
            if (!branch.isBlank() && branches.size() < MAX_BRANCH_COUNT) branches.add(branch);
        }
        return distinctBranches(branches);
    }

    /** 去重排序并校验结果,空列表说明地址或权限有问题。 */
    private List<String> distinctBranches(List<String> branches) {
        List<String> distinct = branches.stream().distinct().sorted(Comparator.naturalOrder()).toList();
        if (distinct.isEmpty()) {
            throw new IllegalArgumentException("未读取到远程分支，请检查仓库地址和访问权限");
        }
        return distinct;
    }

    /** 执行受控 git 命令,超时或失败时给出面向用户的提示,输出只记录行数避免泄露仓库信息。 */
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
                throw new IllegalArgumentException("读取远程分支超时，请检查 Git 服务网络连通性");
            }
        } catch (InterruptedException exception) {
            process.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new IllegalStateException("读取远程分支被中断", exception);
        }
        if (process.exitValue() != 0) {
            LOGGER.warn("git ls-remote 执行失败 exitCode={} outputLines={}", process.exitValue(), countLines(output));
            throw new IllegalArgumentException("读取Git远程分支失败，请检查仓库地址、凭证与目标主机的 git/ssh 环境");
        }
        return output;
    }

    /** 校验仓库地址为受支持且无命令控制字符的协议格式。 */
    private void validateRepositoryUrl(String repositoryUrl) {
        if (!HTTP_REPOSITORY_PATTERN.matcher(repositoryUrl).matches()
                && !SSH_URI_PATTERN.matcher(repositoryUrl).matches()
                && !SSH_SCP_PATTERN.matcher(repositoryUrl).matches()) {
            throw new IllegalArgumentException("Git仓库地址仅支持HTTP(S)或SSH地址");
        }
    }

    /** 判断仓库地址是否为 HTTP 或 HTTPS 协议;内网部署平台常见仅提供 HTTP 访问。 */
    private boolean isHttpRepositoryUrl(String repositoryUrl) {
        return repositoryUrl.startsWith("http://") || repositoryUrl.startsWith("https://");
    }

    /** 提取仓库地址中的主机部分,仅用于日志定位,不记录完整地址与凭证。 */
    private String hostOf(String repositoryUrl) {
        try {
            URI uri = URI.create(repositoryUrl);
            return uri.getHost() == null ? "-" : uri.getHost();
        } catch (IllegalArgumentException exception) {
            return "-";
        }
    }

    /** 规范化私钥文本编码,避免 Windows OpenSSH 读取失败。 */
    private String normalizePrivateKey(String privateKey) {
        String normalized = privateKey.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n');
        return normalized.endsWith("\n") ? normalized : normalized + "\n";
    }

    /** 生成面向用户的失败原因,保留异常类型便于定位。 */
    private String conciseReason(Exception exception) {
        String message = exception.getMessage();
        String detail = message == null || message.isBlank() ? exception.getClass().getSimpleName() : message;
        return detail.length() > 120 ? detail.substring(0, 120) : detail;
    }

    /** 统计命令输出行数,用于日志脱敏。 */
    private int countLines(String output) {
        if (output == null || output.isBlank()) return 0;
        return output.split("\\R").length;
    }

    private boolean isWindows() {
        return System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");
    }

    /** 删除临时凭证目录,失败只记录告警,不影响主流程。 */
    private void deleteQuietly(Path path) {
        if (path == null) return;
        try {
            buildWorkspaceService.deleteRecursively(path);
        } catch (IOException exception) {
            LOGGER.warn("清理分支查询临时目录失败 path={}", path, exception);
        }
    }
}
