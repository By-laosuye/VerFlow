package com.laosuye.verflow.modules.release.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.build.dto.BuildTaskCreateRequest;
import com.laosuye.verflow.modules.build.dto.BuildTaskResponse;
import com.laosuye.verflow.modules.build.entity.BuildArtifact;
import com.laosuye.verflow.modules.build.entity.BuildTask;
import com.laosuye.verflow.modules.build.mapper.BuildArtifactMapper;
import com.laosuye.verflow.modules.build.mapper.BuildTaskMapper;
import com.laosuye.verflow.modules.build.service.BuildExecutionService;
import com.laosuye.verflow.modules.build.service.BuildLogService;
import com.laosuye.verflow.modules.build.service.BuildTaskService;
import com.laosuye.verflow.modules.build.service.BuildWorkspaceService;
import com.laosuye.verflow.modules.release.entity.ReleaseApplication;
import com.laosuye.verflow.modules.release.enums.PackageSourceType;
import com.laosuye.verflow.modules.release.enums.ReleaseStep;
import com.laosuye.verflow.modules.release.mapper.ReleaseApplicationMapper;
import jakarta.annotation.Resource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 发布包解析服务,负责把发布申请快照解析为可直接上传的受控本地文件。
 * 上传包、打包产物和历史包直接读取受控目录并复核 SHA-256;
 * 在线打包来源在发布线程内创建并执行构建任务,构建目录固定使用全局配置的构建临时目录,
 * Git 拉取、依赖安装与 Maven 打包输出会实时镜像到发布执行日志,
 * 构建结束后原始构建日志再归档到本次执行日志目录,便于成功或失败后单独下载排查。
 *
 * @author laosuye
 */
@Service
public class ReleasePackageResolver {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReleasePackageResolver.class);
    /** 构建日志镜像轮询间隔,兼顾实时性与磁盘读取压力。 */
    private static final long BUILD_LOG_POLL_MILLIS = 300L;
    /** 单次镜像最多连续读取的批次,避免历史日志过大时长时间占用发布线程。 */
    private static final int MAX_LOG_DRAIN_ROUNDS = 40;
    /** 构建日志行首标记,便于与发布步骤日志区分。 */
    private static final String BUILD_LOG_PREFIX = "[BUILD] ";
    /** 构建日志中代码检出完成的标记,用于把全局步骤从拉取代码推进到打包构建。 */
    private static final String CHECKOUT_DONE_MARKER = "Git 检出完成";
    /** 在线打包完成后可取用的制品状态。 */
    private static final String ARTIFACT_AVAILABLE = "AVAILABLE";
    /** 构建成功状态。 */
    private static final String BUILD_SUCCESS = "成功";
    /** 构建已取消状态。 */
    private static final String BUILD_CANCELLED = "已取消";

    /** 发布申请数据访问对象,在线打包完成后回写绑定的制品快照。 */
    @Resource
    private ReleaseApplicationMapper releaseApplicationMapper;
    /** 构建任务数据访问对象,用于查询在线打包进度。 */
    @Resource
    private BuildTaskMapper buildTaskMapper;
    /** 构建制品数据访问对象,用于获取在线打包产生的归档制品。 */
    @Resource
    private BuildArtifactMapper buildArtifactMapper;
    /** 构建任务业务服务,复用其快照与校验逻辑创建在线打包任务。 */
    @Autowired
    private BuildTaskService buildTaskService;
    /** 构建执行服务,发布执行时在当前线程内联运行构建。 */
    @Autowired
    private BuildExecutionService buildExecutionService;
    /** 受控构建目录服务,解析全局构建临时目录下的任务工作目录与日志文件。 */
    @Autowired
    private BuildWorkspaceService buildWorkspaceService;
    /** 构建日志读取服务,用于把构建输出实时镜像到发布日志。 */
    @Autowired
    private BuildLogService buildLogService;
    /** 发布包受控存储服务。 */
    @Autowired
    private ReleasePackageStorageService releasePackageStorageService;
    /** 发布日志服务。 */
    @Autowired
    private ReleaseLogService releaseLogService;

    /**
     * 解析本次发布实际使用的发布包文件。
     *
     * @param application 发布申请,在线打包时会回写制品快照
     * @param logFile 发布日志文件
     * @param guard 执行中止检查点,在线打包等待期间生效
     * @param stepListener 全局步骤推进回调,在线打包时把步骤从拉取代码推进到打包构建
     * @return 受控本地发布包文件及其校验信息
     * @throws IOException 本地文件读取失败
     */
    public ResolvedPackage resolve(ReleaseApplication application, Path logFile, ReleaseTaskGuard guard,
            Consumer<ReleaseStep> stepListener) throws IOException {
        Consumer<ReleaseStep> listener = stepListener == null ? step -> { } : stepListener;
        if (PackageSourceType.ONLINE_BUILD.getCode().equals(application.getPackageSourceType())) {
            return resolveOnlineBuild(application, logFile, guard, listener);
        }
        return resolveStoredPackage(application, logFile);
    }

    /** 校验已归档的发布包文件仍然存在且校验值未被篡改。 */
    private ResolvedPackage resolveStoredPackage(ReleaseApplication application, Path logFile) throws IOException {
        if (application.getPackagePath() == null || application.getPackagePath().isBlank()) {
            throw new IllegalArgumentException("发布申请未保存可用发布包,无法执行");
        }
        Path packageFile = releasePackageStorageService.resolveControlledFile(application.getPackagePath());
        if (!Files.isRegularFile(packageFile)) throw new IllegalStateException("发布包文件不存在或不可读取");
        long size = Files.size(packageFile);
        String sha256 = sha256(packageFile);
        if (application.getPackageSha256() != null && !application.getPackageSha256().isBlank()
                && !application.getPackageSha256().equalsIgnoreCase(sha256)) {
            throw new IllegalStateException("发布包校验值与申请快照不一致,文件可能已被替换,请重新发起发布申请");
        }
        String packageName = application.getPackageName() == null || application.getPackageName().isBlank()
                ? packageFile.getFileName().toString() : application.getPackageName();
        releaseLogService.append(logFile, null, ReleaseStep.BUILD_PACKAGE.getCode(),
                "复用已有发布包，无需拉取代码与在线构建：" + packageName);
        releaseLogService.append(logFile, null, ReleaseStep.BUILD_PACKAGE.getCode(),
                "受控文件位置 " + packageFile + "，大小 " + size + " 字节，SHA-256 " + sha256);
        return new ResolvedPackage(packageFile, packageName, size, sha256);
    }

    /**
     * 在线打包来源：在发布执行线程内创建并运行构建任务,构建成功后绑定可用制品。
     * 构建目录固定使用全局配置中的构建临时根目录,构建输出实时镜像到发布日志;
     * 构建失败、取消或超时都会中断发布,不会使用部分产物继续部署。
     */
    private ResolvedPackage resolveOnlineBuild(ReleaseApplication application, Path logFile, ReleaseTaskGuard guard,
            Consumer<ReleaseStep> stepListener) throws IOException {
        if (application.getBuildConfigId() == null || application.getBranchName() == null) {
            throw new IllegalArgumentException("在线打包发布缺少构建配置或分支,无法执行");
        }
        stepListener.accept(ReleaseStep.GIT_CHECKOUT);
        // 只落库不投递线程池:构建在当前发布线程内执行,避免两类任务互相等待空闲线程
        // 任务号按发布版本号生成,本地构建目录与打包记录都能直接对应到版本
        BuildTaskResponse created = buildTaskService.createForInlineBuild(
                new BuildTaskCreateRequest(application.getBuildConfigId(), application.getBranchName()),
                application.getVersionNo());
        application.setBuildTaskId(created.id());
        releaseApplicationMapper.updateById(application);

        Path workspace = resolveBuildWorkspace(created.taskNo());
        Path buildLogFile = buildWorkspaceService.resolveWithin(workspace, "logs/build.log");
        releaseLogService.append(logFile, null, ReleaseStep.GIT_CHECKOUT.getCode(),
                "已创建在线打包任务 " + created.taskNo() + "，构建配置 ID " + application.getBuildConfigId()
                        + "，目标分支 " + application.getBranchName());
        releaseLogService.append(logFile, null, ReleaseStep.GIT_CHECKOUT.getCode(),
                "本机构建工作目录 " + workspace + "（source 源码 / staging 制品暂存 / logs/build.log 构建日志）");
        releaseLogService.append(logFile, null, ReleaseStep.GIT_CHECKOUT.getCode(),
                "开始拉取代码：Git clone 输出以下方 [BUILD] 前缀实时同步，构建原始日志将归档到本次执行目录");

        AtomicBoolean buildPhaseStarted = new AtomicBoolean(false);
        BuildLogMirror mirror = new BuildLogMirror(buildLogFile, logFile, () -> {
            // 构建日志出现“Git 检出完成”后,全局步骤从拉取代码推进到打包构建
            if (!buildPhaseStarted.compareAndSet(false, true)) return;
            stepListener.accept(ReleaseStep.BUILD_PACKAGE);
            releaseLogService.append(logFile, null, ReleaseStep.BUILD_PACKAGE.getCode(),
                    "代码检出完成，进入依赖安装与打包构建阶段");
        });
        mirror.start();
        try {
            runBuildInline(created.id(), created.taskNo(), guard);
        } finally {
            mirror.stopAndFlush();
            archiveBuildLog(application, buildLogFile, logFile);
        }
        stepListener.accept(ReleaseStep.BUILD_PACKAGE);

        BuildTask task = buildTaskMapper.selectById(created.id());
        if (task == null) throw new IllegalStateException("在线打包任务不存在或已删除");
        if (BUILD_CANCELLED.equals(task.getStatus())) throw new ReleaseCancelledException("在线打包已取消");
        if (!BUILD_SUCCESS.equals(task.getStatus())) {
            String reason = task.getFailureReason() == null || task.getFailureReason().isBlank()
                    ? "在线打包未成功，状态：" + task.getStatus() : "在线打包未成功：" + task.getFailureReason();
            releaseLogService.append(logFile, null, ReleaseStep.BUILD_PACKAGE.getCode(),
                    "构建任务 " + task.getTaskNo() + " 结束，状态 " + task.getStatus() + "，原因 " + reason);
            throw new IllegalStateException(reason);
        }
        releaseLogService.append(logFile, null, ReleaseStep.BUILD_PACKAGE.getCode(),
                "在线打包成功，执行耗时 " + (task.getDurationSeconds() == null ? "未知" : task.getDurationSeconds() + " 秒")
                        + "，提交 " + shortCommit(task.getCommitId()) + " " + safeText(task.getCommitMessage()));
        BuildArtifact artifact = findAvailableArtifact(task.getId());
        Path packageFile = releasePackageStorageService.resolveControlledFile(artifact.getStoragePath());
        if (!Files.isRegularFile(packageFile)) throw new IllegalStateException("在线打包制品文件不存在,请重新执行发布");
        application.setPackageName(artifact.getArtifactName());
        application.setPackagePath(artifact.getStoragePath());
        application.setPackageSize(artifact.getFileSize());
        application.setPackageSha256(artifact.getSha256());
        releaseApplicationMapper.updateById(application);
        releaseLogService.append(logFile, null, ReleaseStep.BUILD_PACKAGE.getCode(),
                "已绑定构建制品 " + artifact.getArtifactName() + "，大小 "
                        + (artifact.getFileSize() == null ? 0L : artifact.getFileSize()) + " 字节，SHA-256 "
                        + artifact.getSha256());
        return new ResolvedPackage(packageFile, artifact.getArtifactName(),
                artifact.getFileSize() == null ? 0L : artifact.getFileSize(), artifact.getSha256());
    }

    /** 把构建原始日志归档到本次执行日志目录,便于发布成功后仍可单独下载构建日志。 */
    private void archiveBuildLog(ReleaseApplication application, Path buildLogFile, Path logFile) {
        try {
            releaseLogService.archiveBuildLog(logFile, buildLogFile);
            releaseLogService.append(logFile, null, ReleaseStep.BUILD_PACKAGE.getCode(),
                    "构建原始日志已归档：" + releaseLogService.resolveBuildLogFileIn(logFile));
        } catch (IOException | RuntimeException exception) {
            LOGGER.warn("归档构建日志失败 executionNo={} message={}", application.getExecutionNo(),
                    exception.getMessage());
            releaseLogService.append(logFile, null, ReleaseStep.BUILD_PACKAGE.getCode(),
                    "构建原始日志归档失败，可在打包任务详情中查看：" + exception.getMessage());
        }
    }

    /**
     * 在当前线程之外用虚拟线程运行构建,当前线程负责取消与整体超时检查,
     * 命中取消或超时后先请求构建任务停止,再向上抛出受控异常。
     */
    private void runBuildInline(Long buildTaskId, String taskNo, ReleaseTaskGuard guard) {
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = Thread.ofVirtual().name("verflow-release-build-" + taskNo).start(() -> {
            try {
                buildExecutionService.execute(buildTaskId);
            } catch (Throwable throwable) {
                // 构建执行服务自身已把失败写入任务状态与日志,这里只负责向发布流程传播
                failure.set(throwable);
            }
        });
        try {
            while (worker.isAlive()) {
                try {
                    guard.checkAborted();
                } catch (ReleaseCancelledException | ReleaseTimeoutException exception) {
                    cancelBuildQuietly(buildTaskId);
                    throw exception;
                }
                worker.join(BUILD_LOG_POLL_MILLIS);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            cancelBuildQuietly(buildTaskId);
            throw new IllegalStateException("等待在线打包完成时被中断", exception);
        }
        Throwable throwable = failure.get();
        if (throwable != null) {
            throw new IllegalStateException("在线打包执行异常：" + describe(throwable), throwable);
        }
    }

    /** 请求取消在线打包任务,任务已进入终态时忽略异常,不影响发布侧的取消收敛。 */
    private void cancelBuildQuietly(Long buildTaskId) {
        try {
            buildTaskService.cancel(buildTaskId);
        } catch (RuntimeException exception) {
            LOGGER.warn("请求取消在线打包任务失败 buildTaskId={} message={}", buildTaskId, exception.getMessage());
        }
    }

    /** 解析全局构建临时目录下的任务工作目录,路径始终受控。 */
    private Path resolveBuildWorkspace(String taskNo) {
        return buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot().resolve("workspaces"),
                "build-" + taskNo);
    }

    /** 查询构建任务产生的可用制品,缺失时判定发布失败。 */
    private BuildArtifact findAvailableArtifact(Long buildTaskId) {
        List<BuildArtifact> artifacts = buildArtifactMapper.selectList(Wrappers.<BuildArtifact>lambdaQuery()
                .eq(BuildArtifact::getBuildTaskId, buildTaskId)
                .eq(BuildArtifact::getStatus, ARTIFACT_AVAILABLE)
                .orderByDesc(BuildArtifact::getId));
        if (artifacts.isEmpty()) throw new IllegalStateException("在线打包未产生可用制品,无法继续部署");
        return artifacts.get(0);
    }

    /** 流式计算发布包 SHA-256,用于和申请快照比对。 */
    private String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            try (InputStream inputStream = Files.newInputStream(file)) {
                int read;
                while ((read = inputStream.read(buffer)) > 0) digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException exception) {
            LOGGER.error("当前运行环境不支持 SHA-256 算法", exception);
            throw new IllegalStateException("当前运行环境不支持 SHA-256", exception);
        }
    }

    /** 提取提交号前 12 位,完整提交号在构建记录中仍可查。 */
    private String shortCommit(String commitId) {
        if (commitId == null || commitId.isBlank()) return "未知";
        return commitId.length() <= 12 ? commitId : commitId.substring(0, 12);
    }

    /** 空值转占位符,避免日志出现 null。 */
    private String safeText(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    /** 提取异常摘要,异常无消息时使用类型名。 */
    private String describe(Throwable throwable) {
        String message = throwable.getMessage();
        if (message == null || message.isBlank()) return throwable.getClass().getSimpleName();
        String singleLine = message.replace('\n', ' ').replace('\r', ' ').trim();
        return singleLine.length() <= 500 ? singleLine : singleLine.substring(0, 500);
    }

    /**
     * 构建日志镜像器:按偏移量增量读取构建日志,逐行写入发布日志。
     * 运行期间由独立虚拟线程轮询,停止时再补齐一次尾部内容,保证日志不丢行;
     * 读到代码检出完成标记时触发回调,把全局步骤推进到打包构建。
     */
    private final class BuildLogMirror {

        /** 构建日志绝对路径。 */
        private final Path buildLogFile;
        /** 发布日志绝对路径。 */
        private final Path releaseLogFile;
        /** 代码检出完成回调。 */
        private final Runnable onCodeCheckedOut;
        /** 已镜像的字节偏移。 */
        private long offset;
        /** 轮询线程运行标记。 */
        private volatile boolean running = true;
        /** 镜像线程。 */
        private Thread thread;

        private BuildLogMirror(Path buildLogFile, Path releaseLogFile, Runnable onCodeCheckedOut) {
            this.buildLogFile = buildLogFile;
            this.releaseLogFile = releaseLogFile;
            this.onCodeCheckedOut = onCodeCheckedOut;
        }

        /** 启动镜像线程。 */
        private void start() {
            thread = Thread.ofVirtual().name("verflow-release-build-log").start(() -> {
                while (running) {
                    drain();
                    try {
                        Thread.sleep(BUILD_LOG_POLL_MILLIS);
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        return;
                    }
                }
                drain();
            });
        }

        /** 停止镜像线程并补齐剩余输出。 */
        private void stopAndFlush() {
            running = false;
            if (thread != null) {
                try {
                    thread.join(3000);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }
            drain();
        }

        /** 读取构建日志新增内容并写入发布日志,单次最多补齐固定轮次。 */
        private synchronized void drain() {
            for (int round = 0; round < MAX_LOG_DRAIN_ROUNDS; round++) {
                try {
                    var chunk = buildLogService.read(buildLogFile, offset, false);
                    if (chunk.nextOffset() <= offset) return;
                    offset = chunk.nextOffset();
                    releaseLogService.appendBlock(releaseLogFile, null, null, BUILD_LOG_PREFIX, chunk.content());
                    if (chunk.content().contains(CHECKOUT_DONE_MARKER)) onCodeCheckedOut.run();
                } catch (IOException exception) {
                    LOGGER.warn("镜像构建日志失败 buildLogFile={} message={}", buildLogFile, exception.getMessage());
                    return;
                }
            }
        }
    }

    /**
     * 解析完成的发布包。
     *
     * @param file 受控本地文件
     * @param packageName 发布包展示名称
     * @param size 文件字节大小
     * @param sha256 文件校验值
     */
    public record ResolvedPackage(Path file, String packageName, long size, String sha256) {
    }
}
