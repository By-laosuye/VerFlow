package com.laosuye.verflow.modules.release.service;

import com.laosuye.verflow.modules.host.entity.Host;
import com.laosuye.verflow.modules.host.mapper.HostMapper;
import com.laosuye.verflow.modules.host.service.HostSecretCryptoService;
import com.laosuye.verflow.modules.release.entity.ReleaseApplication;
import com.laosuye.verflow.modules.release.entity.ReleaseApplicationHost;
import com.laosuye.verflow.modules.release.enums.ReleaseHostStep;
import com.laosuye.verflow.modules.release.mapper.ReleaseApplicationHostMapper;
import jakarta.annotation.Resource;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.Locale;
import java.util.Set;
import org.apache.sshd.client.SshClient;
import org.apache.sshd.client.channel.ClientChannel;
import org.apache.sshd.client.channel.ClientChannelEvent;
import org.apache.sshd.client.keyverifier.AcceptAllServerKeyVerifier;
import org.apache.sshd.client.session.ClientSession;
import org.apache.sshd.common.NamedResource;
import org.apache.sshd.common.util.security.SecurityUtils;
import org.apache.sshd.sftp.client.SftpClient;
import org.apache.sshd.sftp.client.SftpClientFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 单台目标主机的受控发布服务。
 * 负责建立 SSH/SFTP 连接并按“检查、备份、上传、停止、替换、启动、健康检查”顺序执行,
 * 所有远端命令均由本服务根据已校验的部署计划生成,不接受任何前端传入的命令、路径或主机信息。
 * 每个受控步骤都会记录连接信息、实际执行命令、命令输出、上传进度与服务启动日志,
 * 使一次发布可以在同一份日志中完整回溯。
 *
 * @author laosuye
 */
@Service
public class ReleaseHostDeployService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReleaseHostDeployService.class);
    /** SSH 建连超时。 */
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(15);
    /** SSH 认证超时。 */
    private static final Duration AUTH_TIMEOUT = Duration.ofSeconds(15);
    /** 文件传输、解压、备份等耗时命令的超时。 */
    private static final Duration COMMAND_TIMEOUT = Duration.ofMinutes(10);
    /** 目录检查、短命令超时。 */
    private static final Duration SHORT_COMMAND_TIMEOUT = Duration.ofSeconds(60);
    /** 上传分块缓冲区大小,64KB 减少读写次数,配合 SSH 通道流控可以跑满可用带宽。 */
    private static final int UPLOAD_BUFFER_SIZE = 64 * 1024;
    /** 单条命令输出写入日志的最大长度,避免超长单行淹没日志。 */
    private static final int MAX_LOG_LINE_LENGTH = 1200;
    /** 日志中记录命令文本的最大长度。 */
    private static final int MAX_COMMAND_LOG_LENGTH = 600;
    /** 失败摘要最大长度,与数据库字段保持一致。 */
    private static final int MAX_REASON_LENGTH = 500;
    /** 固定停止脚本文本,仅允许脚本目录下的固定文件名,不接受页面配置。 */
    private static final String STOP_SCRIPT_NAME = "stop.sh";
    /** 通用成功标记,用于识别远端条件命令的执行结果。 */
    private static final String MARK_OK = "VERFLOW_OK";
    /** 备份完成标记。 */
    private static final String MARK_BACKED_UP = "VERFLOW_BACKED_UP";

    /** 主机数据访问对象,执行期读取最新连接信息与凭证引用。 */
    @Resource
    private HostMapper hostMapper;
    /** 发布申请主机快照数据访问对象,用于回写主机执行状态。 */
    @Resource
    private ReleaseApplicationHostMapper releaseApplicationHostMapper;
    /** 主机登录敏感信息解密服务。 */
    @Autowired
    private HostSecretCryptoService hostSecretCryptoService;
    /** 发布日志服务。 */
    @Autowired
    private ReleaseLogService releaseLogService;

    /**
     * 在单台目标主机上执行完整受控发布流程。
     *
     * @param application 发布申请
     * @param releaseHost 主机执行快照,本方法负责回写其状态与步骤
     * @param plan 已校验的部署计划
     * @param packageFile 受控本地发布包
     * @param logFile 发布日志文件
     * @param guard 取消与超时检查点
     * @param stepListener 主机步骤进入回调,用于聚合全局步骤进度
     */
    public void deploy(ReleaseApplication application, ReleaseApplicationHost releaseHost, ReleaseDeployPlan plan,
            ReleasePackageResolver.ResolvedPackage packageFile, Path logFile, ReleaseTaskGuard guard,
            ReleaseHostStepListener stepListener) {
        Host host = requireEnabledHost(releaseHost);
        startHost(releaseHost);
        HostDeployContext context = new HostDeployContext(releaseHost, plan, packageFile, logFile, guard,
                stepListener);
        appendDeploySummary(context, host);
        SshClient client = SshClient.setUpDefaultClient();
        // V1 仅面向受控内网，与主机连通性测试保持一致，暂不做主机指纹校验。
        client.setServerKeyVerifier(AcceptAllServerKeyVerifier.INSTANCE);
        client.start();
        try (ClientSession session = client.connect(host.getLoginUser(), host.getHostAddress(), host.getSshPort())
                .verify(CONNECT_TIMEOUT)
                .getSession()) {
            addIdentity(session, host);
            session.auth().verify(AUTH_TIMEOUT);
            context.append(null, "SSH 连接与认证成功：" + host.getLoginUser() + "@" + host.getHostAddress() + ":"
                    + host.getSshPort());
            precheck(session, context);
            backup(session, context);
            upload(session, context);
            writeScript(session, context);
            stopService(session, context);
            replacePackage(session, context);
            startService(session, context);
            healthCheck(session, context);
            finishHost(releaseHost, "成功", null);
            context.append(null, "主机发布成功");
        } catch (ReleaseCancelledException exception) {
            finishHost(releaseHost, "已取消", "收到取消请求，主机发布已中断");
            context.append(null, "主机发布已取消");
            throw exception;
        } catch (ReleaseTimeoutException exception) {
            finishHost(releaseHost, "超时", exception.getMessage());
            context.append(null, "主机发布超时：" + exception.getMessage());
            throw exception;
        } catch (Exception exception) {
            String reason = conciseReason(exception);
            LOGGER.error("发布主机执行失败 releaseApplicationId={} hostId={} step={}", application.getId(),
                    releaseHost.getHostId(), releaseHost.getCurrentStep(), exception);
            finishHost(releaseHost, "失败", reason);
            context.append(null, "主机发布失败：" + reason);
            if (exception instanceof RuntimeException runtimeException) throw runtimeException;
            throw new IllegalStateException(reason, exception);
        } finally {
            context.append(null, "释放 SSH 连接");
            client.stop();
        }
    }

    /** 输出本次主机发布的连接与目录摘要,便于先确认目标环境再逐步骤核对。 */
    private void appendDeploySummary(HostDeployContext context, Host host) {
        ReleaseDeployPlan plan = context.plan;
        context.append(null, "目标主机 " + host.getHostName() + "（" + host.getHostAddress() + ":" + host.getSshPort()
                + "），登录用户 " + host.getLoginUser() + "，认证方式 "
                + ("PASSWORD".equals(host.getLoginType()) ? "密码" : "私钥"));
        context.append(null, "应用类型 " + plan.applicationType() + "，部署根目录 " + plan.root()
                + "，部署落点 " + plan.targetPath());
        context.append(null, "发布版本 " + plan.versionNo() + "，上传目录 " + plan.uploadPath()
                + "，备份目录 " + plan.relativeBackupPath() + "（按版本号命名）");
        if (plan.zipPackage()) {
            context.append(null, "ZIP 静态资源：跳过停止服务、启动服务与健康检查");
        } else {
            context.append(null, "脚本目录 " + plan.scriptPath() + "，启动脚本 " + safeText(plan.startScript())
                    + "，服务日志 " + safeText(plan.logFilePath()) + "，启动日志采集等待 "
                    + plan.startupWaitSeconds() + " 秒");
            context.append(null, plan.platformScript()
                    ? "启动脚本由平台生成，发布时将覆盖脚本目录中的 start.sh（脚本内含先停后启）"
                    : "启动脚本为手工维护，平台不会覆盖脚本目录中的文件");
            if (plan.artifactName() != null) {
                context.append(null, "部署制品固定名为 " + plan.artifactName());
            }
            if (plan.logFilePath() == null) {
                context.append(null, "发布配置未指定服务日志路径，启动输出不会被采集，建议配置 logPath 便于排查启动问题");
            }
            if (plan.healthCheckEnabled()) {
                context.append(null, "健康检查 " + plan.healthProtocol() + " 127.0.0.1:" + plan.healthPort()
                        + plan.healthPath() + "，超时 " + plan.healthTimeoutSeconds() + " 秒，最多 "
                        + (plan.retryCount() + 1) + " 次，间隔 " + plan.retryIntervalSeconds() + " 秒");
            } else {
                context.append(null, "发布配置未启用健康检查，将跳过健康检查步骤");
            }
        }
        context.append(null, "发布包 " + context.packageFile.packageName() + "，本地大小 "
                + context.packageFile.size() + " 字节，SHA-256 " + context.packageFile.sha256());
    }

    /** 主机执行前检查:创建上传目录、确认根目录存在并校验必要命令。 */
    private void precheck(ClientSession session, HostDeployContext context) throws Exception {
        ReleaseDeployPlan plan = context.plan;
        runStep(context, ReleaseHostStep.HOST_PRECHECK, () -> {
            executeChecked(session, context, "mkdir -p " + quote(plan.uploadPath()), SHORT_COMMAND_TIMEOUT,
                    "创建远端上传目录失败");
            context.append(ReleaseHostStep.HOST_PRECHECK, "上传目录已就绪：" + plan.uploadPath());
            if (!plan.zipPackage()) {
                executeChecked(session, context, "mkdir -p " + quote(plan.targetPath()), SHORT_COMMAND_TIMEOUT,
                        "创建远端部署目录失败");
                context.append(ReleaseHostStep.HOST_PRECHECK, "部署目录已就绪：" + plan.targetPath());
            }
            if (plan.logFilePath() != null) {
                // 启动脚本输出追加到该日志文件，提前创建父目录避免启动时重定向失败
                executeChecked(session, context, "mkdir -p " + quote(parentOf(plan.logFilePath())),
                        SHORT_COMMAND_TIMEOUT, "创建服务日志目录失败");
                context.append(ReleaseHostStep.HOST_PRECHECK, "服务日志目录已就绪：" + parentOf(plan.logFilePath()));
            }
            CommandResult rootCheck = execute(session, context,
                    "test -d " + quote(plan.root()) + " && echo " + MARK_OK, SHORT_COMMAND_TIMEOUT);
            if (!rootCheck.output().contains(MARK_OK)) {
                throw new IllegalStateException("远端部署根目录不存在：" + plan.root());
            }
            context.append(ReleaseHostStep.HOST_PRECHECK, "部署根目录存在：" + plan.root());
            CommandResult shaCheck = execute(session, context,
                    "command -v sha256sum >/dev/null 2>&1 && echo " + MARK_OK, SHORT_COMMAND_TIMEOUT);
            if (!shaCheck.output().contains(MARK_OK)) {
                throw new IllegalStateException("目标主机未安装 sha256sum，无法校验发布包完整性");
            }
            context.append(ReleaseHostStep.HOST_PRECHECK, "sha256sum 可用");
            if (plan.zipPackage()) {
                CommandResult unzipCheck = execute(session, context,
                        "command -v unzip >/dev/null 2>&1 && echo " + MARK_OK, SHORT_COMMAND_TIMEOUT);
                if (!unzipCheck.output().contains(MARK_OK)) {
                    throw new IllegalStateException("目标主机未安装 unzip，无法解压 ZIP 发布包");
                }
                context.append(ReleaseHostStep.HOST_PRECHECK, "unzip 可用");
            }
            CommandResult disk = execute(session, context,
                    "df -h " + quote(plan.root()) + " 2>/dev/null | tail -n +2", SHORT_COMMAND_TIMEOUT);
            if (disk.exitCode() == 0 && !disk.output().isBlank()) {
                context.append(ReleaseHostStep.HOST_PRECHECK, "磁盘空间：");
                appendOutput(context, ReleaseHostStep.HOST_PRECHECK, disk.output());
            }
        });
    }

    /** 备份当前版本:统一备份到部署根目录下按版本号命名的受控备份目录,便于人工回退。 */
    private void backup(ClientSession session, HostDeployContext context) throws Exception {
        ReleaseDeployPlan plan = context.plan;
        runStep(context, ReleaseHostStep.BACKUP, () -> {
            if (!plan.backupEnabled()) {
                // 关闭备份时不再保留旧版本：删除整个备份根目录（含历史版本），操作结果写入发布日志
                String backupRoot = parentOf(plan.backupPath());
                context.append(ReleaseHostStep.BACKUP, "备份已关闭，清理历史备份目录：" + backupRoot);
                executeChecked(session, context, "rm -rf " + quote(backupRoot), COMMAND_TIMEOUT,
                        "清理历史备份目录失败");
                context.append(ReleaseHostStep.BACKUP, "历史备份目录已清理：" + backupRoot);
                return;
            }
            context.append(ReleaseHostStep.BACKUP, "备份目录（按发布版本 " + plan.versionNo() + " 命名）："
                    + plan.backupPath());
            // 版本号唯一对应一次发布,重建目录可避免同名历史内容与本次备份混在一起
            context.append(ReleaseHostStep.BACKUP, "重建备份目录（先清理同名历史目录，再重新创建）");
            executeChecked(session, context,
                    "rm -rf " + quote(plan.backupPath()) + " && mkdir -p " + quote(plan.backupPath()),
                    SHORT_COMMAND_TIMEOUT, "创建远端备份目录失败");
            context.append(ReleaseHostStep.BACKUP, "备份目录已准备就绪：" + plan.relativeBackupPath());
            String command = plan.zipPackage()
                    ? "if [ -e " + quote(plan.targetPath()) + " ]; then cp -a " + quote(plan.targetPath()) + " "
                            + quote(plan.backupPath() + "/resource") + " && echo " + MARK_BACKED_UP
                            + "; else echo VERFLOW_NO_TARGET; fi"
                    : "if ls " + quote(plan.targetPath()) + "/*.jar >/dev/null 2>&1 || ls "
                            + quote(plan.targetPath()) + "/*.war >/dev/null 2>&1; then cp -p "
                            + quote(plan.targetPath()) + "/*.jar " + quote(plan.backupPath()) + "/ 2>/dev/null; cp -p "
                            + quote(plan.targetPath()) + "/*.war " + quote(plan.backupPath()) + "/ 2>/dev/null; echo "
                            + MARK_BACKED_UP + "; else echo VERFLOW_NO_TARGET; fi";
            CommandResult result = executeChecked(session, context, command, COMMAND_TIMEOUT, "备份当前版本失败");
            if (result.output().contains(MARK_BACKED_UP)) {
                context.releaseHost.setBackupPath(plan.relativeBackupPath());
                releaseApplicationHostMapper.updateById(context.releaseHost);
                context.append(ReleaseHostStep.BACKUP, "已备份当前版本到 " + plan.relativeBackupPath());
                CommandResult listing = execute(session, context, "ls -1 " + quote(plan.backupPath()),
                        SHORT_COMMAND_TIMEOUT);
                if (listing.exitCode() == 0 && !listing.output().isBlank()) {
                    context.append(ReleaseHostStep.BACKUP, "备份内容：");
                    appendOutput(context, ReleaseHostStep.BACKUP, listing.output());
                }
            } else {
                context.append(ReleaseHostStep.BACKUP, "当前版本无既有文件，跳过实际备份");
            }
        });
    }

    /** 上传发布包并通过远端 SHA-256 与大小校验,校验不一致立即终止。 */
    private void upload(ClientSession session, HostDeployContext context) throws Exception {
        ReleaseDeployPlan plan = context.plan;
        Path localFile = context.packageFile.file();
        if (!Files.isRegularFile(localFile)) throw new IllegalStateException("本地发布包文件不存在，无法上传");
        runStep(context, ReleaseHostStep.UPLOAD, () -> {
            context.append(ReleaseHostStep.UPLOAD, "本地文件 " + localFile.getFileName() + "，远端临时文件 "
                    + plan.remotePackagePath());
            uploadFile(session, localFile, plan.remotePackagePath(), context);
            CommandResult shaResult = executeChecked(session, context,
                    "sha256sum " + quote(plan.remotePackagePath()) + " | cut -d' ' -f1",
                    COMMAND_TIMEOUT, "远端校验发布包失败");
            String remoteSha = shaResult.output().trim();
            context.append(ReleaseHostStep.UPLOAD, "远端 SHA-256 " + remoteSha);
            if (!remoteSha.equalsIgnoreCase(context.packageFile.sha256())) {
                throw new IllegalStateException("发布包上传后 SHA-256 与本地不一致，已终止发布");
            }
            long expectedSize = context.packageFile.size();
            CommandResult sizeResult = execute(session, context, "stat -c %s " + quote(plan.remotePackagePath()),
                    SHORT_COMMAND_TIMEOUT);
            if (sizeResult.exitCode() == 0 && expectedSize > 0) {
                long remoteSize = parseLong(sizeResult.output());
                context.append(ReleaseHostStep.UPLOAD, "远端文件大小 " + remoteSize + " 字节");
                if (remoteSize != expectedSize) {
                    throw new IllegalStateException("发布包上传后大小与本地不一致，已终止发布");
                }
            }
            context.append(ReleaseHostStep.UPLOAD,
                    "上传完成，SHA-256 校验通过，大小 " + (expectedSize > 0 ? expectedSize + " 字节" : "未知"));
        });
    }

    /**
     * 写入平台生成的部署脚本。
     * 只写一个 start.sh:脚本内部先停止旧进程再启动,因此不再单独写 stop.sh。
     * 必须在上传之后、启动之前执行;内容来自发布配置快照,执行阶段不再重新渲染,保证历史申请重放时脚本行为一致。
     */
    private void writeScript(ClientSession session, HostDeployContext context) throws Exception {
        ReleaseDeployPlan plan = context.plan;
        if (plan.zipPackage()) {
            skipStep(context, ReleaseHostStep.WRITE_SCRIPT, "ZIP 静态资源无需启动脚本");
            return;
        }
        if (!plan.platformScript()) {
            skipStep(context, ReleaseHostStep.WRITE_SCRIPT, "发布配置为手工维护脚本，未由平台写入");
            return;
        }
        String startPath = plan.scriptPath() + "/" + plan.startScript();
        runStep(context, ReleaseHostStep.WRITE_SCRIPT, () -> {
            executeChecked(session, context, "mkdir -p " + quote(plan.scriptPath()), SHORT_COMMAND_TIMEOUT,
                    "创建远端脚本目录失败");
            writeRemoteText(session, startPath, plan.startScriptContent());
            context.append(ReleaseHostStep.WRITE_SCRIPT, "已写入启动脚本 " + startPath);
            // 脚本必须可执行,否则后续 sh 调用与运维手工执行都会失败
            executeChecked(session, context, "chmod 750 " + quote(startPath),
                    SHORT_COMMAND_TIMEOUT, "设置脚本执行权限失败");
            context.append(ReleaseHostStep.WRITE_SCRIPT, "脚本权限已设置为 750");
        });
    }

    /** 通过 SFTP 把文本内容整体写入远端文件,覆盖同名旧文件。 */
    private void writeRemoteText(ClientSession session, String remotePath, String content) throws IOException {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        try (SftpClient sftp = SftpClientFactory.instance().createSftpClient(session);
                SftpClient.CloseableHandle handle = sftp.open(remotePath, Set.of(SftpClient.OpenMode.Write,
                        SftpClient.OpenMode.Create, SftpClient.OpenMode.Truncate))) {
            sftp.write(handle, 0L, bytes, 0, bytes.length);
        }
    }

    /** 计算本次落盘的制品名:优先使用发布配置的固定名,未配置时使用本次实际发布包文件名。 */
    private String effectiveArtifactName(HostDeployContext context) {
        String configured = context.plan.artifactName();
        if (configured != null && !configured.isBlank()) return configured;
        return ReleaseDeployPlan.deployedPackageName(context.packageFile.packageName());
    }

    /** 停止服务:平台生成的脚本自带先停后启,仅手工维护模式才执行独立的 stop.sh。 */
    private void stopService(ClientSession session, HostDeployContext context) throws Exception {
        if (context.plan.zipPackage()) {
            skipStep(context, ReleaseHostStep.STOP_SERVICE, "ZIP 静态资源无需停止服务");
            return;
        }
        if (context.plan.platformScript()) {
            skipStep(context, ReleaseHostStep.STOP_SERVICE, "平台生成的脚本已包含停止旧进程，随启动步骤一起执行");
            return;
        }
        String stopPath = context.plan.scriptPath() + "/" + STOP_SCRIPT_NAME;
        context.append(ReleaseHostStep.STOP_SERVICE, "检查停止脚本：" + stopPath);
        CommandResult exists = execute(session, context,
                "test -f " + quote(stopPath) + " && echo VERFLOW_FOUND || echo VERFLOW_MISSING", SHORT_COMMAND_TIMEOUT);
        if (!exists.output().contains("VERFLOW_FOUND")) {
            skipStep(context, ReleaseHostStep.STOP_SERVICE, "脚本目录未提供 stop.sh 停止脚本");
            return;
        }
        runStep(context, ReleaseHostStep.STOP_SERVICE, () -> {
            CommandResult result = executeChecked(session, context,
                    "cd " + quote(context.plan.scriptPath()) + " && sh " + quote(STOP_SCRIPT_NAME),
                    COMMAND_TIMEOUT, "停止服务脚本执行失败");
            if (!result.output().isBlank()) {
                context.append(ReleaseHostStep.STOP_SERVICE, "停止脚本输出：");
                appendOutput(context, ReleaseHostStep.STOP_SERVICE, result.output());
            } else {
                context.append(ReleaseHostStep.STOP_SERVICE, "停止脚本无输出，退出码 0");
            }
        });
    }

    /** 替换发布内容:ZIP 解压后整体替换资源目录,JAR/WAR 覆盖部署目录中的制品文件。 */
    private void replacePackage(ClientSession session, HostDeployContext context) throws Exception {
        ReleaseDeployPlan plan = context.plan;
        runStep(context, ReleaseHostStep.REPLACE_PACKAGE, () -> {
            if (plan.zipPackage()) {
                context.append(ReleaseHostStep.REPLACE_PACKAGE, "清理并重建解压目录：" + plan.unpackPath());
                executeChecked(session, context, "rm -rf " + quote(plan.unpackPath()), SHORT_COMMAND_TIMEOUT,
                        "清理远端解压目录失败");
                executeChecked(session, context, "mkdir -p " + quote(plan.unpackPath()), SHORT_COMMAND_TIMEOUT,
                        "创建远端解压目录失败");
                executeChecked(session, context, "unzip -q -o " + quote(plan.remotePackagePath()) + " -d "
                        + quote(plan.unpackPath()), COMMAND_TIMEOUT, "解压 ZIP 发布包失败");
                context.append(ReleaseHostStep.REPLACE_PACKAGE, "解压完成，开始替换资源目录 " + plan.targetPath());
                // 手工压缩整个文件夹时,包内顶层目录会与资源目录同名而叠加;同名才剥层,避免误剥正常包结构
                String topDirectory = ZipLayoutInspector.inspect(context.packageFile.file());
                String targetPath = plan.targetPath();
                String targetDirectoryName = targetPath.substring(targetPath.lastIndexOf('/') + 1);
                boolean stripTopDirectory = !topDirectory.isEmpty() && topDirectory.equals(targetDirectoryName);
                String sourcePath = stripTopDirectory ? plan.unpackPath() + "/" + topDirectory : plan.unpackPath();
                if (stripTopDirectory) {
                    context.append(ReleaseHostStep.REPLACE_PACKAGE,
                            "检测到包内顶层目录 " + topDirectory + " 与资源目录同名，已自动剥除该层");
                }
                executeChecked(session, context, "rm -rf " + quote(targetPath), COMMAND_TIMEOUT,
                        "删除旧资源目录失败");
                executeChecked(session, context, "mkdir -p " + quote(parentOf(targetPath)),
                        SHORT_COMMAND_TIMEOUT, "创建资源目录父目录失败");
                executeChecked(session, context, "mv " + quote(sourcePath) + " " + quote(targetPath),
                        COMMAND_TIMEOUT, "替换资源目录失败");
                if (stripTopDirectory) {
                    // 剥层后解压根目录只剩元数据残留,清理掉避免占用临时目录
                    executeChecked(session, context, "rm -rf " + quote(plan.unpackPath()), SHORT_COMMAND_TIMEOUT,
                            "清理远端解压目录失败");
                }
                context.append(ReleaseHostStep.REPLACE_PACKAGE, "资源目录已替换：" + targetPath);
                CommandResult count = execute(session, context,
                        "find " + quote(plan.targetPath()) + " -type f 2>/dev/null | wc -l", SHORT_COMMAND_TIMEOUT);
                if (count.exitCode() == 0 && !count.output().isBlank()) {
                    context.append(ReleaseHostStep.REPLACE_PACKAGE, "资源文件数量 " + count.output().trim());
                }
            } else {
                // 部署制品名优先使用配置的固定名,未配置时才取本次解析出的发布包文件名;
                // 固定名的价值是让启动脚本与 WAR 的 context path 不随包名版本号漂移
                String target = plan.targetPath() + "/" + effectiveArtifactName(context);
                // 先在同目录暂存再 mv 覆盖:cp -f 是原地截断写入,旧进程仍持有该文件时可能读到半截 jar/war;
                // 同目录 mv 等价 rename,旧进程继续持有旧 inode、新进程拿到新文件,因此无需提前停止服务
                String staged = plan.targetPath() + "/.verflow-staged";
                context.append(ReleaseHostStep.REPLACE_PACKAGE, "覆盖部署制品：" + target);
                executeChecked(session, context,
                        "cp -f " + quote(plan.remotePackagePath()) + " " + quote(staged)
                                + " && mv -f " + quote(staged) + " " + quote(target),
                        COMMAND_TIMEOUT, "替换部署制品失败");
                CommandResult listing = execute(session, context, "ls -lh " + quote(target), SHORT_COMMAND_TIMEOUT);
                if (listing.exitCode() == 0 && !listing.output().isBlank()) {
                    appendOutput(context, ReleaseHostStep.REPLACE_PACKAGE, listing.output());
                }
            }
            executeChecked(session, context, "rm -f " + quote(plan.remotePackagePath()), SHORT_COMMAND_TIMEOUT,
                    "清理远端临时发布包失败");
            context.append(ReleaseHostStep.REPLACE_PACKAGE, "远端临时发布包已清理");
            if (!plan.backupEnabled() && isRemovableUploadPath(plan)) {
                // 仅在上传目录是部署根目录下的独立子目录时才整体删除，避免误删部署根目录本身
                context.append(ReleaseHostStep.REPLACE_PACKAGE, "备份已关闭，清理临时上传目录：" + plan.uploadPath());
                executeChecked(session, context, "rm -rf " + quote(plan.uploadPath()), COMMAND_TIMEOUT,
                        "清理临时上传目录失败");
                context.append(ReleaseHostStep.REPLACE_PACKAGE, "临时上传目录已清理：" + plan.uploadPath());
            }
        });
    }

    /** 判断上传目录是否为部署根目录下的独立子目录，只有这种情况才允许整体删除。 */
    private boolean isRemovableUploadPath(ReleaseDeployPlan plan) {
        String root = plan.root();
        String upload = plan.uploadPath();
        return !upload.equals(root) && upload.startsWith(root.endsWith("/") ? root : root + "/");
    }

    /** 启动服务:在脚本目录后台执行发布配置指定的启动脚本,输出追加到受控日志文件。 */
    private void startService(ClientSession session, HostDeployContext context) throws Exception {
        ReleaseDeployPlan plan = context.plan;
        if (plan.zipPackage()) {
            skipStep(context, ReleaseHostStep.START_SERVICE, "ZIP 静态资源无需启动服务");
            return;
        }
        if (plan.startScript() == null) {
            skipStep(context, ReleaseHostStep.START_SERVICE, "发布配置未指定启动脚本");
            return;
        }
        runStep(context, ReleaseHostStep.START_SERVICE, () -> {
            String startPath = plan.scriptPath() + "/" + plan.startScript();
            // 脚本缺失必须立即失败:后台子 shell 会让外层退出码恒为 0,否则会出现"发布成功但服务没起"的假成功
            CommandResult exists = execute(session, context,
                    "test -f " + quote(startPath) + " && echo VERFLOW_FOUND || echo VERFLOW_MISSING",
                    SHORT_COMMAND_TIMEOUT);
            if (!exists.output().contains("VERFLOW_FOUND")) {
                throw new IllegalStateException("启动脚本不存在：" + startPath
                        + "，请检查脚本目录配置，或在发布配置中启用平台生成脚本");
            }
            StringBuilder command = new StringBuilder("cd ").append(quote(plan.scriptPath())).append(" && (");
            // 制品名由平台注入,脚本不必猜测本次落盘的包名;WAR 容器模式由容器自动加载,无需注入
            if (!"WAR".equalsIgnoreCase(plan.applicationType())) {
                command.append("APP_JAR=").append(quote(effectiveArtifactName(context))).append(' ');
            }
            // 日志重定向由脚本内部负责,执行命令不再指定日志:这样手工直接执行脚本的行为与平台执行一致。
            // 这里的 /dev/null 只是兜底,防止脚本在重定向生效前报错、或通道关闭后写管道导致脚本被打断
            command.append("nohup sh ").append(quote(plan.startScript())).append(" >/dev/null 2>&1");
            command.append(" &) ; echo VERFLOW_STARTED");
            context.append(ReleaseHostStep.START_SERVICE,
                    "启动脚本 " + plan.startScript() + "，输出由脚本自行写入 " + safeText(plan.logFilePath()));
            CommandResult result = executeChecked(session, context, command.toString(), SHORT_COMMAND_TIMEOUT,
                    "启动服务脚本执行失败");
            if (!result.output().contains("VERFLOW_STARTED")) {
                throw new IllegalStateException("启动脚本未返回启动确认标记，请检查脚本内容");
            }
            context.append(ReleaseHostStep.START_SERVICE, "启动命令已在后台提交，开始采集服务启动日志（最多等待 "
                    + plan.startupWaitSeconds() + " 秒）");
            // 先确认进程已经启动并输出日志,再进入健康检查,避免过早探测导致误判失败
            awaitStartupLog(session, context);
        });
    }

    /**
     * 启动后等待并采集服务启动日志。
     * 按 2 秒一次比对服务日志文件大小,有新输出就立即写入发布日志并判定是否已出现启动完成标志;
     * 达到等待上限仍无标志时进入健康检查,后续重试期间由
     * {@link #appendStartupLogDuringHealthCheck} 继续采集,避免应用尚未启动时日志突然中断。
     */
    private void awaitStartupLog(ClientSession session, HostDeployContext context) throws Exception {
        String logFilePath = context.plan.logFilePath();
        if (logFilePath == null) {
            context.append(ReleaseHostStep.START_SERVICE, "发布配置未指定服务日志文件，无法采集启动日志，直接进入健康检查");
            return;
        }
        long deadline = System.currentTimeMillis() + context.plan.startupWaitSeconds() * 1000L;
        long lastSize = serviceLogSize(session, logFilePath);
        context.serviceLogOffset = lastSize;
        int round = 0;
        boolean captured = false;
        while (System.currentTimeMillis() < deadline) {
            context.guard.checkAborted();
            Thread.sleep(2000);
            round++;
            long size = serviceLogSize(session, logFilePath);
            if (size <= lastSize) {
                context.append(ReleaseHostStep.START_SERVICE,
                        "等待服务启动输出（已等待 " + round * 2 + " 秒，当前日志大小 " + sizeText(size) + "）");
                continue;
            }
            String delta = readServiceLogDelta(session, logFilePath, lastSize);
            long addedBytes = size - Math.max(lastSize, 0);
            lastSize = size;
            context.serviceLogOffset = lastSize;
            captured = true;
            if (!delta.isBlank()) {
                context.append(ReleaseHostStep.START_SERVICE,
                        "服务启动日志（第 " + round + " 次采集，新增 " + bytes(addedBytes) + "，日志大小 "
                                + sizeText(size) + "）：");
                appendOutputLimited(context, ReleaseHostStep.START_SERVICE, delta, 120);
            }
            if (containsStartupMarker(delta)) {
                context.append(ReleaseHostStep.START_SERVICE, "服务输出已出现启动完成标志，进入健康检查");
                return;
            }
        }
        if (captured) {
            context.append(ReleaseHostStep.START_SERVICE, "启动日志采集窗口结束，尚未发现启动完成标志，进入健康检查（期间继续采集服务日志）");
        } else {
            context.append(ReleaseHostStep.START_SERVICE, "等待 " + context.plan.startupWaitSeconds()
                    + " 秒内服务日志无新增输出，进入健康检查（期间继续采集服务日志）");
        }
    }

    /**
     * 健康检查每次探测前继续采集服务日志新增内容。
     * 应用启动可能慢于启动日志等待窗口,健康检查重试期间若只打印 curl 失败会让发布日志看起来“断了”;
     * 这里沿用启动阶段的读取位置,只输出增量,避免重复刷屏。
     */
    private void appendStartupLogDuringHealthCheck(ClientSession session, HostDeployContext context) {
        String logFilePath = context.plan.logFilePath();
        if (logFilePath == null) return;
        long size = serviceLogSize(session, logFilePath);
        if (size < 0) return;
        long lastSize = context.serviceLogOffset;
        if (lastSize < 0) {
            // 启动阶段未读到日志文件(文件刚开始创建),本轮只记录位置,下一轮再输出增量
            context.serviceLogOffset = size;
            return;
        }
        if (size <= lastSize) return;
        String delta = readServiceLogDelta(session, logFilePath, lastSize);
        context.serviceLogOffset = size;
        if (delta.isBlank()) return;
        context.append(ReleaseHostStep.HEALTH_CHECK, "服务启动日志继续输出（新增 "
                + bytes(size - Math.max(lastSize, 0)) + "，日志大小 " + sizeText(size) + "）：");
        appendOutputLimited(context, ReleaseHostStep.HEALTH_CHECK, delta, 60);
        if (containsStartupMarker(delta)) {
            context.append(ReleaseHostStep.HEALTH_CHECK, "服务输出已出现启动完成标志");
        }
    }

    /** 读取远端服务日志文件大小,文件不存在或读取失败时返回 -1。 */
    private long serviceLogSize(ClientSession session, String logFilePath) {
        try {
            CommandResult result = executeQuiet(session,
                    "stat -c %s " + quote(logFilePath) + " 2>/dev/null", SHORT_COMMAND_TIMEOUT);
            return result.exitCode() == 0 ? parseLong(result.output()) : -1L;
        } catch (IOException exception) {
            return -1L;
        }
    }

    /** 静默读取服务日志末尾若干行,不写入命令日志,避免轮询探测刷屏。 */
    private String readServiceLogTail(ClientSession session, String logFilePath, int lines) {
        try {
            CommandResult result = executeQuiet(session,
                    "tail -n " + lines + " " + quote(logFilePath) + " 2>/dev/null", SHORT_COMMAND_TIMEOUT);
            return result.exitCode() == 0 ? result.output() : "";
        } catch (IOException exception) {
            return "";
        }
    }

    /**
     * 只读取服务日志在指定偏移量之后新增的内容,避免重复采集同一段启动输出。
     *
     * @param session SSH 会话
     * @param logFilePath 远端服务日志路径
     * @param fromSize 上次已经读取到的字节数,文件原先不存在时传 -1
     * @return 新增内容,读取失败时返回空字符串
     */
    private String readServiceLogDelta(ClientSession session, String logFilePath, long fromSize) {
        long from = fromSize < 0 ? 1 : fromSize + 1;
        try {
            CommandResult result = executeQuiet(session,
                    "tail -c +" + from + " " + quote(logFilePath) + " 2>/dev/null", SHORT_COMMAND_TIMEOUT);
            return result.exitCode() == 0 ? result.output() : "";
        } catch (IOException exception) {
            return "";
        }
    }

    /** 逐行写入命令输出并限制单次行数,超出时保留尾部内容,避免一次采集淹没日志。 */
    private void appendOutputLimited(HostDeployContext context, ReleaseHostStep step, String output, int maxLines) {
        if (output == null || output.isBlank()) return;
        String[] lines = output.split("\r?\n");
        int start = 0;
        if (lines.length > maxLines) {
            start = lines.length - maxLines;
            context.append(step, "……前 " + start + " 行启动日志已省略……");
        }
        for (int index = start; index < lines.length; index++) {
            String line = lines[index].stripTrailing();
            if (line.isBlank()) continue;
            context.append(step, "    " + truncateLogLine(line));
        }
    }

    /** 判断服务日志末尾是否已经出现常见启动完成标志。 */
    private boolean containsStartupMarker(String text) {
        if (text == null || text.isBlank()) return false;
        String lower = text.toLowerCase(Locale.ROOT);
        return lower.contains("started in") || lower.contains("tomcat started") || lower.contains("jvm running for")
                || lower.contains("server started") || lower.contains("listening on") || lower.contains("ready in")
                || lower.contains("started successfully") || lower.contains("startup completed")
                || lower.contains("application startup") || lower.contains("started on port");
    }

    /** 日志大小展示,未知时给出可读说明。 */
    private String sizeText(long size) {
        return size < 0 ? "文件暂不存在" : bytes(size);
    }

    /** 健康检查:按配置的协议、端口、路径与重试策略探测本机服务状态。 */
    private void healthCheck(ClientSession session, HostDeployContext context) throws Exception {
        ReleaseDeployPlan plan = context.plan;
        if (plan.zipPackage()) {
            skipStep(context, ReleaseHostStep.HEALTH_CHECK, "ZIP 静态资源无需健康检查");
            return;
        }
        if (!plan.healthCheckEnabled()) {
            skipStep(context, ReleaseHostStep.HEALTH_CHECK, "发布配置未启用健康检查");
            return;
        }
        runStep(context, ReleaseHostStep.HEALTH_CHECK, () -> {
            int attempts = plan.retryCount() + 1;
            String lastMessage = "无响应";
            for (int attempt = 1; attempt <= attempts; attempt++) {
                context.guard.checkAborted();
                appendStartupLogDuringHealthCheck(session, context);
                HealthProbeResult result = probeHealth(session, context, plan);
                if (result.passed()) {
                    context.append(ReleaseHostStep.HEALTH_CHECK, "健康检查通过（第 " + attempt + " 次）："
                            + result.message());
                    appendServiceLogTail(session, context, 40);
                    return;
                }
                lastMessage = result.message();
                context.append(ReleaseHostStep.HEALTH_CHECK,
                        "健康检查未通过（第 " + attempt + "/" + attempts + " 次）：" + lastMessage);
                if (attempt < attempts) sleepWithGuard(context, plan.retryIntervalSeconds());
            }
            appendServiceLogTail(session, context, 60);
            throw new IllegalStateException("健康检查未通过：" + lastMessage);
        });
    }

    /** 执行一次健康检查探测,HTTP(S) 使用远端 curl,TCP 使用 bash 端口连通性测试。 */
    private HealthProbeResult probeHealth(ClientSession session, HostDeployContext context, ReleaseDeployPlan plan)
            throws IOException {
        if ("TCP".equals(plan.healthProtocol())) {
            CommandResult result = execute(session, context,
                    "bash -c \"exec 3<>/dev/tcp/127.0.0.1/" + plan.healthPort() + "\" && echo " + MARK_OK,
                    SHORT_COMMAND_TIMEOUT);
            if (result.output().contains(MARK_OK)) return new HealthProbeResult(true, "TCP 端口可连接");
            return new HealthProbeResult(false, result.exitCode() == 127
                    ? "目标主机未提供 bash，无法执行 TCP 探测" : "TCP 端口不可连接，退出码=" + result.exitCode());
        }
        boolean https = "HTTPS".equals(plan.healthProtocol());
        String url = (https ? "https" : "http") + "://127.0.0.1:" + plan.healthPort() + plan.healthPath();
        StringBuilder command = new StringBuilder("curl -k -s -m ").append(plan.healthTimeoutSeconds())
                .append(" -o /dev/null -w '%{http_code}'");
        if (!"GET".equals(plan.healthMethod())) command.append(" -X ").append(plan.healthMethod());
        command.append(' ').append(quote(url));
        CommandResult result = execute(session, context, command.toString(), SHORT_COMMAND_TIMEOUT);
        if (result.exitCode() != 0) {
            return new HealthProbeResult(false, "curl 探测失败，退出码=" + result.exitCode());
        }
        int statusCode = (int) parseLong(result.output());
        if (plan.expectedStatusCodes().contains(statusCode)) {
            return new HealthProbeResult(true, "HTTP 状态码 " + statusCode);
        }
        return new HealthProbeResult(false, "HTTP 状态码 " + statusCode + " 不在预期范围内，期望 "
                + plan.expectedStatusCodes());
    }

    /** 读取服务日志末尾若干行并写入发布日志,用于确认应用启动与运行状态。 */
    private void appendServiceLogTail(ClientSession session, HostDeployContext context, int lines) {
        String logFilePath = context.plan.logFilePath();
        if (logFilePath == null) return;
        String tailText = readServiceLogTail(session, logFilePath, lines);
        if (tailText.isBlank()) {
            context.append(ReleaseHostStep.HEALTH_CHECK, "服务日志暂无可读输出：" + logFilePath);
            return;
        }
        context.append(ReleaseHostStep.HEALTH_CHECK, "服务日志最后 " + lines + " 行（" + logFilePath + "）：");
        appendOutput(context, ReleaseHostStep.HEALTH_CHECK, tailText);
    }

    /** 执行受控步骤并在开始与完成时写入日志、耗时与主机当前步骤。 */
    private void runStep(HostDeployContext context, ReleaseHostStep step, RemoteStep action) throws Exception {
        context.guard.checkAborted();
        context.enterStep(step);
        context.append(step, "开始");
        long startedAt = System.currentTimeMillis();
        action.run();
        context.append(step, "完成，耗时 " + secondsSince(startedAt) + " 秒");
    }

    /** 记录被跳过的可选步骤,保证页面步骤进度与实际情况一致。 */
    private void skipStep(HostDeployContext context, ReleaseHostStep step, String reason) {
        context.guard.checkAborted();
        context.enterStep(step);
        context.append(step, "已跳过：" + reason);
    }

    /**
     * 通过 SSH exec 通道把本地发布包流式写入远端文件。
     * 这里不使用 SFTP 逐块写入:SFTP 同步 API 每写 32KB 就要等一次请求响应,
     * 遇到高时延或 Nagle 合并时吞吐会掉到几百 KB/s;exec 通道走 SSH 自身的流控窗口,
     * 连续写入可接近 scp 的速度,且不额外依赖远端工具,只需要登录 shell 支持重定向。
     * 写入结果通过 cat 的退出码判定,失败时把远端错误输出带进日志。
     */
    private void uploadFile(ClientSession session, Path source, String remotePath, HostDeployContext context)
            throws IOException {
        long total = Files.size(source);
        long startedAt = System.currentTimeMillis();
        int lastReportedPercent = -10;
        ByteArrayOutputStream errBuffer = new ByteArrayOutputStream();
        try (ClientChannel channel = session.createExecChannel("cat > " + quote(remotePath))) {
            channel.setOut(new ByteArrayOutputStream());
            channel.setErr(errBuffer);
            channel.open().verify(CONNECT_TIMEOUT);
            long position = 0;
            try (InputStream input = Files.newInputStream(source);
                    OutputStream output = channel.getInvertedIn()) {
                byte[] buffer = new byte[UPLOAD_BUFFER_SIZE];
                int length;
                while ((length = input.read(buffer)) >= 0) {
                    if (length == 0) continue;
                    output.write(buffer, 0, length);
                    position += length;
                    int percent = total <= 0 ? 100 : (int) (position * 100 / total);
                    if (percent >= lastReportedPercent + 10 || position == total) {
                        context.append(ReleaseHostStep.UPLOAD, "上传进度 " + percent + "%（" + bytes(position) + " / "
                                + bytes(total) + "）");
                        lastReportedPercent = percent;
                    }
                }
                // 关闭写入流即向远端发送 EOF,cat 才会结束并把内容落盘
                output.flush();
            }
            Set<ClientChannelEvent> events = channel.waitFor(Set.of(ClientChannelEvent.CLOSED),
                    COMMAND_TIMEOUT.toMillis());
            if (!events.contains(ClientChannelEvent.CLOSED)) {
                throw new IllegalStateException("上传发布包超时，远端未在 " + COMMAND_TIMEOUT.toMinutes() + " 分钟内接收完成");
            }
            Integer exitStatus = channel.getExitStatus();
            if (exitStatus == null || exitStatus != 0) {
                String detail = errBuffer.toString(StandardCharsets.UTF_8).trim();
                throw new IllegalStateException("远端写入发布包失败" + (detail.isEmpty() ? "" : "：" + detail));
            }
        }
        long elapsedMillis = Math.max(1L, System.currentTimeMillis() - startedAt);
        context.append(ReleaseHostStep.UPLOAD, "上传结束，耗时 " + seconds(elapsedMillis) + " 秒，平均速度 "
                + bytes(total * 1000 / elapsedMillis) + "/s");
    }

    /** 执行远端命令并收集合并后的标准输出与错误输出,命令文本同步写入发布日志。 */
    private CommandResult execute(ClientSession session, HostDeployContext context, String command, Duration timeout)
            throws IOException {
        context.appendCommand("$ " + truncateCommand(command));
        CommandResult result = executeQuiet(session, command, timeout);
        return new CommandResult(result.exitCode(), tail(result.output()));
    }

    /** 执行远端命令但不写入命令日志且不截断输出,用于启动等待期间的高频轮询与增量日志采集。 */
    private CommandResult executeQuiet(ClientSession session, String command, Duration timeout) throws IOException {
        try (ClientChannel channel = session.createExecChannel(command)) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            channel.setOut(buffer);
            channel.setErr(buffer);
            channel.open().verify(CONNECT_TIMEOUT);
            Set<ClientChannelEvent> events = channel.waitFor(Set.of(ClientChannelEvent.CLOSED), timeout.toMillis());
            if (!events.contains(ClientChannelEvent.CLOSED)) {
                channel.close(true);
                return new CommandResult(-1, "命令执行超过 " + timeout.toSeconds() + " 秒，已中断");
            }
            Integer exitStatus = channel.getExitStatus();
            return new CommandResult(exitStatus == null ? -1 : exitStatus, buffer.toString(StandardCharsets.UTF_8));
        }
    }

    /** 执行远端命令,退出码非 0 时抛出带输出摘要的异常。 */
    private CommandResult executeChecked(ClientSession session, HostDeployContext context, String command,
            Duration timeout, String failureMessage) throws IOException {
        CommandResult result = execute(session, context, command, timeout);
        if (result.exitCode() != 0) {
            String detail = result.output().isBlank() ? "" : "：" + result.output();
            throw new IllegalStateException(failureMessage + detail);
        }
        return result;
    }

    /** 按登录方式向当前 SSH 会话添加认证身份,明文仅存在于当前调用栈。 */
    private void addIdentity(ClientSession session, Host host) throws Exception {
        String secret = hostSecretCryptoService.decrypt(host.getEncryptedLoginSecret(), host.getLoginSecretIv());
        if ("PASSWORD".equals(host.getLoginType())) {
            session.addPasswordIdentity(secret);
            return;
        }
        Collection<KeyPair> keyPairs;
        try {
            keyPairs = SecurityUtils.getKeyPairResourceParser().loadKeyPairs(null,
                    NamedResource.ofName("release-host-key"), null,
                    new ByteArrayInputStream(secret.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException | IOException exception) {
            // 私钥解析失败通常是类型不受支持或设置了口令,直接抛出可读原因便于在发布日志中定位
            throw new IllegalStateException("主机私钥无法解析，请确认私钥内容完整、未设置口令，且类型为 RSA、ECDSA 或 Ed25519", exception);
        }
        for (KeyPair keyPair : keyPairs) session.addPublicKeyIdentity(keyPair);
    }

    /** 满足取消与超时响应要求的分片等待,避免长间隔重试期间无法及时中止。 */
    private void sleepWithGuard(HostDeployContext context, int seconds) throws InterruptedException {
        long deadline = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            context.guard.checkAborted();
            Thread.sleep(200);
        }
    }

    /** 校验目标主机仍存在且处于启用状态,执行阶段不回退到已停用主机。 */
    private Host requireEnabledHost(ReleaseApplicationHost releaseHost) {
        Host host = hostMapper.selectById(releaseHost.getHostId());
        if (host == null) throw new IllegalStateException("目标主机不存在：" + releaseHost.getHostName());
        if (!Integer.valueOf(1).equals(host.getStatus())) {
            throw new IllegalStateException("目标主机已停用：" + releaseHost.getHostName());
        }
        return host;
    }

    /** 标记主机开始执行。 */
    private void startHost(ReleaseApplicationHost releaseHost) {
        releaseHost.setStatus("执行中");
        releaseHost.setStartTime(LocalDateTime.now());
        releaseHost.setEndTime(null);
        releaseHost.setDurationSeconds(null);
        releaseHost.setFailureReason(null);
        releaseApplicationHostMapper.updateById(releaseHost);
    }

    /** 标记主机进入终态并计算耗时。 */
    private void finishHost(ReleaseApplicationHost releaseHost, String status, String failureReason) {
        releaseHost.setStatus(status);
        releaseHost.setFailureReason(failureReason);
        releaseHost.setEndTime(LocalDateTime.now());
        releaseHost.setDurationSeconds(releaseHost.getStartTime() == null ? 0
                : (int) ChronoUnit.SECONDS.between(releaseHost.getStartTime(), releaseHost.getEndTime()));
        releaseApplicationHostMapper.updateById(releaseHost);
    }

    /** 对远端路径或脚本名做单引号转义,阻断命令拼接注入。 */
    private String quote(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("远端路径或脚本名不能为空");
        if (value.indexOf('\u0000') >= 0 || value.contains("\n") || value.contains("\r")) {
            throw new IllegalArgumentException("远端路径或脚本名不合法");
        }
        return "'" + value.replace("'", "'\\''") + "'";
    }

    /** 取远端绝对路径的父目录,根目录时返回自身。 */
    private String parentOf(String path) {
        int index = path.lastIndexOf('/');
        return index <= 0 ? "/" : path.substring(0, index);
    }

    /** 解析命令输出的长整型,无法解析时返回 -1。 */
    private long parseLong(String value) {
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException exception) {
            return -1L;
        }
    }

    /** 截断命令输出,保留首尾信息,避免超长输出淹没发布日志。 */
    private String tail(String output) {
        String trimmed = output == null ? "" : output.trim();
        if (trimmed.length() <= MAX_LOG_LINE_LENGTH) return trimmed;
        int headLength = MAX_LOG_LINE_LENGTH / 3;
        int tailLength = MAX_LOG_LINE_LENGTH - headLength;
        return trimmed.substring(0, headLength) + "\n……中间输出已省略……\n"
                + trimmed.substring(trimmed.length() - tailLength);
    }

    /** 将命令输出逐行写入发布日志,保持原始换行结构。 */
    private void appendOutput(HostDeployContext context, ReleaseHostStep step, String output) {
        if (output == null || output.isBlank()) return;
        for (String rawLine : output.split("\r?\n")) {
            String line = rawLine.stripTrailing();
            if (line.isBlank()) continue;
            context.append(step, "    " + truncateLogLine(line));
        }
    }

    /** 单行日志截断,保留尾部关键信息。 */
    private String truncateLogLine(String line) {
        if (line.length() <= MAX_LOG_LINE_LENGTH) return line;
        return "…" + line.substring(line.length() - MAX_LOG_LINE_LENGTH);
    }

    /** 命令文本截断,避免超长命令整行写入日志。 */
    private String truncateCommand(String command) {
        if (command == null) return "";
        return command.length() <= MAX_COMMAND_LOG_LENGTH ? command : command.substring(0, MAX_COMMAND_LOG_LENGTH) + "…";
    }

    /** 字节数展示,自动换算为 MB 便于阅读上传进度。 */
    private String bytes(long value) {
        if (value < 1024) return value + " B";
        if (value < 1024L * 1024) return String.format(Locale.ROOT, "%.1f KB", value / 1024.0);
        return String.format(Locale.ROOT, "%.1f MB", value / (1024.0 * 1024));
    }

    /** 秒数展示,保留一位小数。 */
    private String seconds(long millis) {
        return String.format(Locale.ROOT, "%.1f", millis / 1000.0);
    }

    /** 计算从指定时间点到现在的秒数。 */
    private String secondsSince(long startedAt) {
        return seconds(System.currentTimeMillis() - startedAt);
    }

    /** 空值统一展示为占位符。 */
    private String safeText(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    /** 提取面向用户的脱敏失败原因。 */
    private String conciseReason(Exception exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) return "主机发布执行异常，请查看执行日志";
        return message.length() <= MAX_REASON_LENGTH ? message : message.substring(0, MAX_REASON_LENGTH);
    }

    /**
     * 单台主机执行上下文,统一承载申请、主机、部署计划、发布包与日志位置。
     */
    private final class HostDeployContext {

        /** 主机执行快照。 */
        private final ReleaseApplicationHost releaseHost;
        /** 已校验的部署计划。 */
        private final ReleaseDeployPlan plan;
        /** 受控本地发布包。 */
        private final ReleasePackageResolver.ResolvedPackage packageFile;
        /** 发布日志文件。 */
        private final Path logFile;
        /** 取消与超时检查点。 */
        private final ReleaseTaskGuard guard;
        /** 主机步骤进入回调,用于聚合全局步骤。 */
        private final ReleaseHostStepListener stepListener;
        /** 服务启动日志已读取到的字节位置,由启动等待与健康检查阶段共享,避免重复输出。 */
        private long serviceLogOffset = -1;

        private HostDeployContext(ReleaseApplicationHost releaseHost, ReleaseDeployPlan plan,
                ReleasePackageResolver.ResolvedPackage packageFile, Path logFile, ReleaseTaskGuard guard,
                ReleaseHostStepListener stepListener) {
            this.releaseHost = releaseHost;
            this.plan = plan;
            this.packageFile = packageFile;
            this.logFile = logFile;
            this.guard = guard;
            this.stepListener = stepListener == null ? ReleaseHostStepListener.NOOP : stepListener;
        }

        /** 记录主机进入新步骤并通知聚合监听器。 */
        private void enterStep(ReleaseHostStep step) {
            releaseHost.setCurrentStep(step.getCode());
            releaseApplicationHostMapper.updateById(releaseHost);
            stepListener.onHostStep(releaseHost.getHostId(), step);
        }

        /** 追加带主机与步骤前缀的发布日志。 */
        private void append(ReleaseHostStep step, String message) {
            releaseLogService.append(logFile, releaseHost.getHostAddress(), step == null ? null : step.getCode(),
                    message);
        }

        /** 追加远端命令日志,步骤前缀取当前执行步骤,保证命令与所属步骤可对应。 */
        private void appendCommand(String message) {
            releaseLogService.append(logFile, releaseHost.getHostAddress(), releaseHost.getCurrentStep(), message);
        }
    }

    /** 远端命令执行结果。 */
    private record CommandResult(int exitCode, String output) {
    }

    /** 健康检查单次探测结果。 */
    private record HealthProbeResult(boolean passed, String message) {
    }

    /** 可抛出异常的受控步骤动作。 */
    @FunctionalInterface
    private interface RemoteStep {
        /** 执行步骤内容。 */
        void run() throws Exception;
    }
}
