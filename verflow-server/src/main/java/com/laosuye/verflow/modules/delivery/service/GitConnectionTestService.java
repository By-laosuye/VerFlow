package com.laosuye.verflow.modules.delivery.service;

import com.laosuye.verflow.modules.delivery.dto.GitConnectionTestResponse;
import com.laosuye.verflow.modules.delivery.dto.GitConnectionTestRequest;
import com.laosuye.verflow.modules.delivery.entity.ApplicationSourceConfig;
import com.laosuye.verflow.modules.delivery.entity.GitCredential;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.time.Duration;
import java.util.Base64;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.sshd.client.SshClient;
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier;
import org.apache.sshd.client.session.ClientSession;
import org.apache.sshd.common.NamedResource;
import org.apache.sshd.common.util.security.SecurityUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;

/**
 * Git 仓库受控连通性测试服务。
 * 仅测试已保存应用代码来源，避免将接口变成面向任意地址的内网探测入口。
 *
 * @author laosuye
 */
@Service
public class GitConnectionTestService {

    private static final Logger LOGGER = LoggerFactory.getLogger(GitConnectionTestService.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(8);
    private static final long RESULT_TIMEOUT_SECONDS = 12L;
    private static final Pattern SSH_SCP_PATTERN = Pattern.compile("^[^@\\s]+@([^:\\s]+):.+$");

    @Autowired
    private ApplicationSourceConfigService applicationSourceConfigService;

    @Autowired
    private GitCredentialService gitCredentialService;

    @Autowired
    @Qualifier("verflowTaskExecutor")
    private ThreadPoolTaskExecutor verflowTaskExecutor;

    /** 测试已保存代码来源关联的 Git 服务连通性和认证。 */
    public GitConnectionTestResponse test(Long applicationId) {
        ApplicationSourceConfig sourceConfig = applicationSourceConfigService.getRequiredSourceConfig(applicationId);
        return testSource(applicationId, sourceConfig.getRepositoryUrl(), sourceConfig.getGitCredentialId());
    }

    /** 使用当前表单草稿测试 Git 服务，不要求先保存代码来源配置。 */
    public GitConnectionTestResponse testDraft(Long applicationId, GitConnectionTestRequest request) {
        // 仅验证应用存在；仓库地址和凭证来自当前受登录保护的表单请求。
        applicationSourceConfigService.getByApplicationId(applicationId);
        return testSource(applicationId, request.repositoryUrl().trim(), request.gitCredentialId());
    }

    /** 使用仓库地址和已保存凭证引用执行受控连通性测试。 */
    private GitConnectionTestResponse testSource(Long applicationId, String repositoryUrl, Long gitCredentialId) {
        if (gitCredentialId == null) {
            return testPublicHttpRepository(repositoryUrl);
        }
        GitCredential credential = gitCredentialService.getRequiredEnabledCredential(gitCredentialId);
        String traceId = MDC.get("traceId");
        LOGGER.info("开始Git仓库连通性测试 applicationId={} credentialType={}", applicationId, credential.getCredentialType());
        try {
            GitConnectionTestResponse response = CompletableFuture.supplyAsync(
                            () -> executeWithTraceId(traceId, () -> connect(repositoryUrl, credential)), verflowTaskExecutor)
                    .get(RESULT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            LOGGER.info("Git仓库连通性测试完成 applicationId={} success={}", applicationId, response.success());
            return response;
        } catch (Exception exception) {
            LOGGER.error("Git仓库连通性测试执行异常 applicationId={}", applicationId, exception);
            return new GitConnectionTestResponse(false, "Git连通性测试超时或执行失败");
        }
    }

    /** 按仓库地址协议执行对应的认证测试：HTTP(S) 走 Basic 认证，SSH 走私钥认证，凭证类型不再限制。 */
    private GitConnectionTestResponse connect(String repositoryUrl, GitCredential credential) {
        String secret = gitCredentialService.decryptSecret(credential);
        if (isHttpRepositoryUrl(repositoryUrl)) {
            return testHttpRepository(repositoryUrl, credential.getLoginName(), secret);
        }
        return testSshRepository(repositoryUrl, credential.getLoginName(), secret);
    }

    /** 使用 Basic 认证请求已保存的 HTTP/HTTPS Git 地址，只返回脱敏成功或失败结果。 */
    private GitConnectionTestResponse testHttpRepository(String repositoryUrl, String loginName, String password) {
        if (!isHttpRepositoryUrl(repositoryUrl)) {
            return new GitConnectionTestResponse(false, "Git仓库地址协议不支持HTTP认证");
        }
        try {
            String basicAuth = Base64.getEncoder().encodeToString((loginName + ":" + password).getBytes(StandardCharsets.UTF_8));
            HttpClient client = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).followRedirects(HttpClient.Redirect.NORMAL).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(repositoryUrl))
                    .timeout(CONNECT_TIMEOUT)
                    .header("Authorization", "Basic " + basicAuth)
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .build();
            int statusCode = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            return statusCode >= 200 && statusCode < 400
                    ? new GitConnectionTestResponse(true, "Git服务连接和认证成功")
                    : new GitConnectionTestResponse(false, "Git服务连接或认证失败，请检查仓库地址和凭证");
        } catch (Exception exception) {
            LOGGER.warn("Git服务连接或认证失败", exception);
            return new GitConnectionTestResponse(false, "Git服务连接或认证失败，请检查仓库地址和凭证");
        }
    }

    /** 通过 SSH 连接和私钥认证验证已保存 SSH Git 地址。 */
    private GitConnectionTestResponse testSshRepository(String repositoryUrl, String loginName, String privateKey) {
        SshEndpoint endpoint = parseSshEndpoint(repositoryUrl);
        if (endpoint == null) {
            return new GitConnectionTestResponse(false, "SSH Git仓库地址格式非法");
        }
        SshClient client = SshClient.setUpDefaultClient();
        // Git 服务主机指纹纳入后续部署信任库管理；当前仅在已保存的内网仓库地址上执行认证测试。
        client.setServerKeyVerifier(AcceptAllServerKeyVerifier.INSTANCE);
        client.start();
        try (ClientSession session = client.connect(loginName, endpoint.host(), endpoint.port()).verify(CONNECT_TIMEOUT).getSession()) {
            Collection<KeyPair> keyPairs;
            try {
                keyPairs = SecurityUtils.getKeyPairResourceParser().loadKeyPairs(
                        null, NamedResource.ofName("git-private-key"), null,
                        new ByteArrayInputStream(privateKey.getBytes(StandardCharsets.UTF_8)));
            } catch (GeneralSecurityException | IOException exception) {
                LOGGER.warn("Git私钥解析失败：{}", exception.getMessage());
                return new GitConnectionTestResponse(false,
                        "Git私钥无法解析，请确认私钥内容完整、未设置口令，且类型为 RSA、ECDSA 或 Ed25519");
            }
            for (KeyPair keyPair : keyPairs) {
                session.addPublicKeyIdentity(keyPair);
            }
            session.auth().verify(CONNECT_TIMEOUT);
            return new GitConnectionTestResponse(true, "SSH Git服务连接和认证成功");
        } catch (Exception exception) {
            LOGGER.warn("SSH Git服务连接或认证失败", exception);
            return new GitConnectionTestResponse(false, "SSH Git服务连接或认证失败，请检查仓库地址和凭证");
        } finally {
            client.stop();
        }
    }

    /** 未选择凭证时只允许测试公开 HTTP/HTTPS Git 服务可达性。 */
    private GitConnectionTestResponse testPublicHttpRepository(String repositoryUrl) {
        if (!isHttpRepositoryUrl(repositoryUrl)) {
            return new GitConnectionTestResponse(false, "SSH Git仓库必须选择凭证后才能测试");
        }
        try {
            HttpClient client = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).followRedirects(HttpClient.Redirect.NORMAL).build();
            HttpRequest request = HttpRequest.newBuilder(URI.create(repositoryUrl))
                    .timeout(CONNECT_TIMEOUT).method("HEAD", HttpRequest.BodyPublishers.noBody()).build();
            int statusCode = client.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            return statusCode >= 200 && statusCode < 400
                    ? new GitConnectionTestResponse(true, "公开Git服务连接成功")
                    : new GitConnectionTestResponse(false, "公开Git服务连接失败，请检查仓库地址");
        } catch (Exception exception) {
            LOGGER.warn("公开Git服务连接失败", exception);
            return new GitConnectionTestResponse(false, "公开Git服务连接失败，请检查仓库地址");
        }
    }

    /** 判断仓库地址是否为 HTTP 或 HTTPS 协议;内网部署平台常见仅提供 HTTP 访问。 */
    private boolean isHttpRepositoryUrl(String repositoryUrl) {
        return repositoryUrl.startsWith("http://") || repositoryUrl.startsWith("https://");
    }

    /** 解析受应用代码来源服务校验过的 SSH URI 或 SCP 风格 Git 地址。 */
    private SshEndpoint parseSshEndpoint(String repositoryUrl) {
        try {
            if (repositoryUrl.startsWith("ssh://")) {
                URI uri = URI.create(repositoryUrl);
                return uri.getHost() == null ? null : new SshEndpoint(uri.getHost(), uri.getPort() > 0 ? uri.getPort() : 22);
            }
            Matcher matcher = SSH_SCP_PATTERN.matcher(repositoryUrl);
            return matcher.matches() ? new SshEndpoint(matcher.group(1), 22) : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** 在线程池线程中恢复请求追踪标识。 */
    private GitConnectionTestResponse executeWithTraceId(String traceId, Supplier<GitConnectionTestResponse> task) {
        if (traceId == null) {
            return task.get();
        }
        try (MDC.MDCCloseable ignored = MDC.putCloseable("traceId", traceId)) {
            return task.get();
        }
    }

    /** SSH 服务端地址。 */
    private record SshEndpoint(String host, int port) {
    }
}
