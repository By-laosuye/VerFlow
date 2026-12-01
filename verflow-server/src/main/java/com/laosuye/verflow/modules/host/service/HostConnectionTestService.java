package com.laosuye.verflow.modules.host.service;

import com.laosuye.verflow.modules.host.dto.HostConnectionTestResponse;
import com.laosuye.verflow.modules.host.dto.HostRequest;
import com.laosuye.verflow.modules.host.entity.Host;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.time.Duration;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.apache.sshd.client.SshClient;
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier;
import org.apache.sshd.client.session.ClientSession;
import org.apache.sshd.common.NamedResource;
import org.apache.sshd.common.util.security.SecurityUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

/**
 * SSH 主机连通性测试服务，支持已保存主机和未保存表单的受控测试。
 *
 * @author laosuye
 */
@Service
public class HostConnectionTestService {

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(8);
    private static final long RESULT_TIMEOUT_SECONDS = 15L;
    private static final Logger LOGGER = LoggerFactory.getLogger(HostConnectionTestService.class);

    /** 主机数据读取服务。 */
    @Autowired
    private HostService hostService;

    /** 登录敏感信息解密服务。 */
    @Autowired
    private HostSecretCryptoService hostSecretCryptoService;

    /** 应用内置异步任务线程池。 */
    @Autowired
    @Qualifier("verflowTaskExecutor")
    private ThreadPoolTaskExecutor verflowTaskExecutor;

    /**
     * 在线程池中执行 SSH 连接和认证测试，并等待受限时长返回结果。
     *
     * @param hostId 主机主键
     * @return 脱敏测试结果
     */
    public HostConnectionTestResponse test(Long hostId) {
        Host host = hostService.getRequiredEnabledHost(hostId);
        String traceId = MDC.get("traceId");
        LOGGER.info("开始执行已保存主机 SSH 连通性测试 hostId={} loginType={}", hostId, host.getLoginType());
        try {
            HostConnectionTestResponse response = CompletableFuture.supplyAsync(
                            () -> executeWithTraceId(traceId, () -> connect(host)), verflowTaskExecutor)
                    .get(RESULT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            LOGGER.info("已保存主机 SSH 连通性测试完成 hostId={} success={}", hostId, response.success());
            return response;
        } catch (Exception exception) {
            LOGGER.error("已保存主机 SSH 连通性测试执行异常 hostId={}", hostId, exception);
            return new HostConnectionTestResponse(false, "SSH连接测试超时或执行失败");
        }
    }

    /**
     * 使用当前表单内容测试 SSH 连通性，不保存主机记录或登录敏感内容。
     *
     * @param request 已通过登录态保护的主机表单内容
     * @return 脱敏测试结果
     */
    public HostConnectionTestResponse testDraft(HostRequest request) {
        hostService.validateForConnectionTest(request);
        String traceId = MDC.get("traceId");
        Host host = new Host();
        host.setHostAddress(request.hostAddress().trim());
        host.setSshPort(request.sshPort());
        host.setLoginUser(request.loginUser().trim());
        host.setLoginType(request.loginType().trim());
        LOGGER.info("开始执行临时主机 SSH 连通性测试 hostGroupId={} loginType={}",
                request.hostGroupId(), host.getLoginType());
        try {
            HostConnectionTestResponse response = CompletableFuture.supplyAsync(
                            () -> executeWithTraceId(traceId, () -> connect(host, request.loginSecret())), verflowTaskExecutor)
                    .get(RESULT_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            LOGGER.info("临时主机 SSH 连通性测试完成 hostGroupId={} success={}",
                    request.hostGroupId(), response.success());
            return response;
        } catch (Exception exception) {
            LOGGER.error("临时主机 SSH 连通性测试执行异常 hostGroupId={}", request.hostGroupId(), exception);
            return new HostConnectionTestResponse(false, "SSH连接测试超时或执行失败");
        }
    }

    /** 执行实际连接和认证，异常信息不向调用方暴露底层连接细节。 */
    private HostConnectionTestResponse connect(Host host) {
        String loginSecret = hostSecretCryptoService.decrypt(
                host.getEncryptedLoginSecret(), host.getLoginSecretIv());
        return connect(host, loginSecret);
    }

    /** 以短暂存在内存中的登录内容执行连接和认证。 */
    private HostConnectionTestResponse connect(Host host, String loginSecret) {
        SshClient client = SshClient.setUpDefaultClient();
        // V1 仅用于受控内网，暂不进行主机指纹校验。
        client.setServerKeyVerifier(AcceptAllServerKeyVerifier.INSTANCE);
        client.start();
        try (ClientSession session = client.connect(host.getLoginUser(), host.getHostAddress(), host.getSshPort())
                .verify(CONNECT_TIMEOUT)
                .getSession()) {
            addIdentity(session, host.getLoginType(), loginSecret);
            session.auth().verify(CONNECT_TIMEOUT);
            return new HostConnectionTestResponse(true, "SSH连接测试成功");
        } catch (Exception exception) {
            LOGGER.warn("SSH 连接或认证失败 hostId={} loginType={}", host.getId(), host.getLoginType(), exception);
            // 私钥解析问题要单独提示,否则用户只会看到“请检查主机配置”而查不到真实原因
            if (exception instanceof IllegalStateException && exception.getCause() instanceof GeneralSecurityException) {
                return new HostConnectionTestResponse(false, exception.getMessage());
            }
            return new HostConnectionTestResponse(false, "SSH连接或认证失败，请检查主机配置");
        } finally {
            client.stop();
        }
    }

    /** 根据登录方式向当前 SSH 会话添加认证身份。 */
    private void addIdentity(ClientSession session, String loginType, String loginSecret) throws Exception {
        if ("PASSWORD".equals(loginType)) {
            session.addPasswordIdentity(loginSecret);
            return;
        }
        Collection<KeyPair> keyPairs;
        try {
            keyPairs = SecurityUtils.getKeyPairResourceParser().loadKeyPairs(
                    null,
                    NamedResource.ofName("host-private-key"),
                    null,
                    new ByteArrayInputStream(loginSecret.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException | IOException exception) {
            throw new IllegalStateException("主机私钥无法解析，请确认私钥内容完整、未设置口令，且类型为 RSA、ECDSA 或 Ed25519", exception);
        }
        for (KeyPair keyPair : keyPairs) {
            session.addPublicKeyIdentity(keyPair);
        }
    }

    /** 在线程池线程中恢复当前请求追踪标识，使异步日志可与访问日志关联。 */
    private HostConnectionTestResponse executeWithTraceId(
            String traceId,
            Supplier<HostConnectionTestResponse> task) {
        if (traceId == null) {
            return task.get();
        }
        try (MDC.MDCCloseable ignored = MDC.putCloseable("traceId", traceId)) {
            return task.get();
        }
    }
}
