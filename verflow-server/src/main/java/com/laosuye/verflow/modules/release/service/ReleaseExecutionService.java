package com.laosuye.verflow.modules.release.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.common.support.LogTextSanitizer;
import com.laosuye.verflow.modules.build.dto.BuildTaskLogResponse;
import com.laosuye.verflow.modules.build.service.BuildWorkspaceService;
import com.laosuye.verflow.modules.database.dto.DbScriptReleaseResult;
import com.laosuye.verflow.modules.database.service.DbScriptExecutionService;
import com.laosuye.verflow.modules.host.entity.Host;
import com.laosuye.verflow.modules.host.mapper.HostMapper;
import com.laosuye.verflow.modules.host.service.HostSecretCryptoService;
import com.laosuye.verflow.modules.message.dto.MessageCommand;
import com.laosuye.verflow.modules.message.enums.MessageType;
import com.laosuye.verflow.modules.message.service.MessageDispatcher;
import com.laosuye.verflow.modules.release.dto.ReleaseConfigSnapshot;
import com.laosuye.verflow.modules.release.dto.ReleaseExecutionHostResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseExecutionResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseExecutionStepResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseLogContentResponse;
import com.laosuye.verflow.modules.release.entity.ReleaseApplication;
import com.laosuye.verflow.modules.release.entity.ReleaseApplicationHost;
import com.laosuye.verflow.modules.release.enums.PackageSourceType;
import com.laosuye.verflow.modules.release.enums.ReleaseHostStep;
import com.laosuye.verflow.modules.release.enums.ReleaseStatus;
import com.laosuye.verflow.modules.release.enums.ReleaseStep;
import com.laosuye.verflow.modules.release.enums.ReleaseTaskType;
import com.laosuye.verflow.modules.release.mapper.ReleaseApplicationHostMapper;
import com.laosuye.verflow.modules.release.mapper.ReleaseApplicationMapper;
import com.laosuye.verflow.modules.system.service.OperationLogService;
import jakarta.annotation.Resource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 发布执行服务,负责把待执行的发布申请推进为一次真实的主机部署。
 * 职责包括执行前置校验、状态流转、内置线程池异步调度、串行/有限并行主机编排、
 * 取消与超时收敛、执行详情汇总和受控日志增量读取;
 * 具体远端操作委托给 {@link ReleaseHostDeployService},发布包解析委托给 {@link ReleasePackageResolver}。
 *
 * @author laosuye
 */
@Service
public class ReleaseExecutionService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReleaseExecutionService.class);
    /** 发布申请终态集合,终态不允许再次执行或取消。 */
    private static final List<String> TERMINAL_STATUSES = List.of(ReleaseStatus.SUCCESS.getValue(),
            ReleaseStatus.FAILED.getValue(), ReleaseStatus.CANCELLED.getValue(), ReleaseStatus.TIMEOUT.getValue());
    /** 主机终态集合,用于统计发布结果。 */
    private static final List<String> HOST_FAILURE_STATUSES = List.of(ReleaseStatus.FAILED.getValue(),
            ReleaseStatus.TIMEOUT.getValue());
    /** 执行编号中的时间部分格式。 */
    private static final DateTimeFormatter EXECUTION_NO_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    /** 失败原因最大长度,与数据库字段长度保持一致。 */
    private static final int MAX_REASON_LENGTH = 500;
    /** 未开始主机的失败原因前缀。 */
    private static final String PENDING_REASON_PREFIX = "未开始执行：";
    /** 日志详情单次返回的最大字节数,超出时返回尾部内容并提供完整下载。 */
    private static final long MAX_FULL_LOG_BYTES = 2L * 1024 * 1024;

    /** 发布申请数据访问对象。 */
    @Resource
    private ReleaseApplicationMapper releaseApplicationMapper;
    /** 发布申请主机快照数据访问对象。 */
    @Resource
    private ReleaseApplicationHostMapper releaseApplicationHostMapper;
    /** 主机数据访问对象,执行前校验主机状态。 */
    @Resource
    private HostMapper hostMapper;
    /** JSON 解析器,用于读取发布配置快照。 */
    @Resource
    private ObjectMapper objectMapper;
    /** 主机登录敏感信息解密服务,执行前确认凭证可解密。 */
    @Autowired
    private HostSecretCryptoService hostSecretCryptoService;
    /** 受控目录服务,用于解析已保存的日志路径。 */
    @Autowired
    private BuildWorkspaceService buildWorkspaceService;
    /** 发布日志服务。 */
    @Autowired
    private ReleaseLogService releaseLogService;
    /** 发布包解析服务。 */
    @Autowired
    private ReleasePackageResolver releasePackageResolver;
    /** 单主机受控发布服务。 */
    @Autowired
    private ReleaseHostDeployService releaseHostDeployService;
    /** 发布互斥与取消标记服务。 */
    @Autowired
    private ReleaseConcurrencyService releaseConcurrencyService;
    /** 数据库脚本执行服务,发布前执行关联库的未同步脚本。 */
    @Autowired
    private DbScriptExecutionService dbScriptExecutionService;
    /** 内置异步任务线程池,发布执行不在 HTTP 请求线程中运行。 */
    @Autowired
    private ThreadPoolTaskExecutor verflowTaskExecutor;
    /** 操作日志服务,记录异步发布的成功、失败、超时与取消终态。 */
    @Autowired
    private OperationLogService operationLogService;
    /** 消息分发器,发布终态写入数据库后推送站内消息。 */
    @Autowired
    private MessageDispatcher messageDispatcher;

    /** 单次发布整体执行时限,默认 60 分钟,可在部署配置中通过属性覆盖。 */
    @Value("${verflow.release.execution-timeout-minutes:60}")
    private int executionTimeoutMinutes;

    /**
     * 发起一次发布执行。
     * 仅“待排队”申请可以发起,状态通过条件更新保证只被提交一次;
     * 发布锁按应用与环境互斥,防止同一批主机被并发变更。
     *
     * @param id 发布申请主键
     * @return 发起后的执行详情
     */
    @Transactional(rollbackFor = Exception.class)
    public ReleaseExecutionResponse execute(Long id) {
        ReleaseApplication application = getRequired(id);
        requireWaiting(application);
        List<ReleaseApplicationHost> hosts = loadHosts(id);
        if (hosts.isEmpty()) throw new IllegalArgumentException("发布申请未保存目标主机，无法执行");
        ensurePackageSourceReady(application);
        ensureNoActiveExecution(application);
        String executionNo = createExecutionNo();
        application.setExecutionNo(executionNo);
        // 提前校验发布配置快照与受控参数，避免进入执行后才因参数缺失失败
        validateDeployPlan(application);
        Path logFile = releaseLogService.resolveLogFile(logKey(application, executionNo));
        if (!releaseConcurrencyService.acquire(application.getApplicationId(), application.getEnvironmentId(),
                executionNo)) {
            throw new IllegalStateException("该应用在当前环境已有执行中的发布，请等待完成后再发起");
        }
        try {
            markRunning(application, executionNo);
            resetHosts(hosts);
            releaseLogService.append(logFile, null, null, "收到发布执行请求，执行编号 " + executionNo);
        } catch (RuntimeException exception) {
            // 状态更新或日志初始化失败时必须释放锁，避免应用-环境被长期占用
            releaseConcurrencyService.release(application.getApplicationId(), application.getEnvironmentId(),
                    executionNo);
            throw exception;
        }
        submitAfterCommit(id);
        LOGGER.info("发起发布执行 releaseApplicationId={} executionNo={} hostCount={}", id, executionNo, hosts.size());
        return toResponse(getRequired(id), loadHosts(id));
    }

    /**
     * 查询发布执行进度,终态与日志轮询均以此响应为准。
     *
     * @param id 发布申请主键
     * @return 执行详情
     */
    public ReleaseExecutionResponse get(Long id) {
        return toResponse(getRequired(id), loadHosts(id));
    }

    /**
     * 请求取消发布。
     * 待排队申请直接置为已取消;执行中申请写入取消标记,由执行线程在下一个检查点收敛,
     * 避免在远端文件替换中途被强制断开。
     *
     * @param id 发布申请主键
     */
    @Transactional(rollbackFor = Exception.class)
    public void cancel(Long id) {
        ReleaseApplication application = getRequired(id);
        if (TERMINAL_STATUSES.contains(application.getStatus())) {
            throw new IllegalStateException("终态发布不能取消，当前状态：" + ReleaseStatus.labelOf(application.getStatus()));
        }
        if (ReleaseStatus.WAITING.getValue().equals(application.getStatus())) {
            ReleaseApplication update = new ReleaseApplication();
            update.setId(id);
            update.setStatus(ReleaseStatus.CANCELLED.getValue());
            // 未执行即取消时停留在第一个步骤,步骤条展示为整体未执行
            update.setCurrentStep(ReleaseStep.PRECHECK.getCode());
            update.setEndTime(LocalDateTime.now());
            update.setDurationSeconds(0);
            int changed = releaseApplicationMapper.update(update, Wrappers.<ReleaseApplication>lambdaUpdate()
                    .eq(ReleaseApplication::getId, id)
                    .eq(ReleaseApplication::getStatus, ReleaseStatus.WAITING.getValue()));
            if (changed == 0) throw new IllegalStateException("发布申请状态已变更，请刷新后重试");
            markUnstartedHosts(id, ReleaseStatus.CANCELLED.getValue(), "发布已取消");
            // 待排队取消没有执行编号，消息幂等键以主键兜底；当前处于事务中，事务提交后再投递
            publishTerminalMessage(application, 0, ReleaseStatus.CANCELLED.getValue(), null);
            LOGGER.info("取消待执行发布 releaseApplicationId={}", id);
            return;
        }
        releaseConcurrencyService.requestCancel(application.getExecutionNo());
        appendQuietly(application, ReleaseStep.FINISH.getCode(), "收到取消请求，未开始的主机不再执行");
        LOGGER.info("请求取消执行中的发布 releaseApplicationId={} executionNo={}", id, application.getExecutionNo());
    }

    /**
     * 按安全偏移量读取发布日志。
     *
     * @param id 发布申请主键
     * @param offset 客户端已读取的字节偏移量
     * @return 增量日志内容
     * @throws IOException 日志文件读取失败
     */
    public BuildTaskLogResponse readLog(Long id, long offset) throws IOException {
        ReleaseApplication application = getRequired(id);
        boolean finished = TERMINAL_STATUSES.contains(application.getStatus());
        if (application.getLogFilePath() == null || application.getLogFilePath().isBlank()) {
            return new BuildTaskLogResponse(offset, offset, finished, "");
        }
        Path logFile = buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(),
                application.getLogFilePath());
        return releaseLogService.read(logFile, offset, finished);
    }

    /**
     * 读取完整执行日志,用于发布结束后的日志详情查看。
     * 文件超过单次返回上限时返回尾部内容,并提示可下载完整日志。
     *
     * @param id 发布申请主键
     * @return 日志全文与文件信息
     * @throws IOException 日志读取失败
     */
    public ReleaseLogContentResponse readFullLog(Long id) throws IOException {
        ReleaseApplication application = getRequired(id);
        String executionNo = application.getExecutionNo();
        boolean executed = (executionNo != null && !executionNo.isBlank())
                || (application.getLogFilePath() != null && !application.getLogFilePath().isBlank());
        if (!executed) {
            return new ReleaseLogContentResponse(null, "", 0L, false, false);
        }
        Path logFile = resolveLogFile(application);
        ReleaseLogService.LogContent content = releaseLogService.readFull(logFile, MAX_FULL_LOG_BYTES);
        boolean buildLogAvailable = Files.isRegularFile(releaseLogService.resolveBuildLogFileIn(logFile));
        return new ReleaseLogContentResponse(executionNo, content.content(), content.size(), content.truncated(),
                buildLogAvailable);
    }

    /**
     * 解析日志下载文件,支持发布执行日志与在线打包原始日志。
     *
     * @param id 发布申请主键
     * @param type 日志类型:release 发布日志、build 构建日志
     * @return 可下载的受控文件与建议文件名
     */
    public LogDownload resolveDownload(Long id, String type) {
        ReleaseApplication application = getRequired(id);
        String executionNo = application.getExecutionNo();
        if ((executionNo == null || executionNo.isBlank())
                && (application.getLogFilePath() == null || application.getLogFilePath().isBlank())) {
            throw new IllegalArgumentException("该发布申请尚未执行，没有可下载的执行日志");
        }
        boolean buildLog = "build".equalsIgnoreCase(type);
        Path releaseLogFile = resolveLogFile(application);
        Path file = buildLog ? releaseLogService.resolveBuildLogFileIn(releaseLogFile) : releaseLogFile;
        if (!Files.isRegularFile(file)) {
            throw new IllegalArgumentException(buildLog ? "本次发布没有在线打包日志" : "执行日志文件不存在或已被清理");
        }
        // 下载文件名带上发布版本号,便于本地按版本归档
        return new LogDownload(file, logKey(application, executionNo) + (buildLog ? "-build.log" : "-release.log"));
    }

    /**
     * 读取日志下载内容,统一剥离终端控制序列。
     * 升级前落盘的日志仍带颜色码,直接下发会让下载下来的文件继续显示乱码。
     *
     * @param download 待下载的日志文件
     * @return 清洗后的 UTF-8 内容
     * @throws IOException 读取失败
     */
    public byte[] readDownloadContent(LogDownload download) throws IOException {
        String text = Files.readString(download.file(), StandardCharsets.UTF_8);
        return LogTextSanitizer.sanitize(text).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * 异步执行入口:依次执行前检查、在线构建、主机发布和结果汇总。
     * 任何异常都收敛为失败或超时状态,不触发隐式自动回滚,已完成主机保留现场与日志。
     */
    private void executeAsync(Long id) {
        ReleaseApplication application = getRequired(id);
        Path resolvedLogFile = null;
        try {
            final Path logFile = resolveLogFile(application);
            resolvedLogFile = logFile;
            if (!ReleaseStatus.RUNNING.getValue().equals(application.getStatus())) {
                LOGGER.info("发布申请不在执行中状态，跳过异步执行 releaseApplicationId={} status={}", id,
                        application.getStatus());
                return;
            }
            ReleaseTaskGuard guard = createGuard(application);
            List<ReleaseApplicationHost> hosts = loadHosts(id);
            ReleaseConfigSnapshot snapshot = readSnapshot(application.getDeploymentConfigSnapshotJson());
            ReleaseDeployPlan plan = ReleaseDeployPlan.from(application, snapshot);
            appendStartLogs(application, snapshot, plan, hosts, logFile);

            updateStep(application, ReleaseStep.PRECHECK);
            precheck(hosts, logFile);
            guard.checkAborted();

            appendBuildStepIntro(application, logFile);
            ReleasePackageResolver.ResolvedPackage packageFile = releasePackageResolver.resolve(application, logFile,
                    guard, step -> advanceStep(application, logFile, step));
            guard.checkAborted();

            executeDatabaseScripts(application, snapshot, logFile);
            guard.checkAborted();

            ReleaseStepTracker tracker = new ReleaseStepTracker(hosts.size(),
                    step -> advanceStep(application, logFile, step));
            dispatch(application, plan, packageFile, logFile, guard, hosts, tracker);

            finishByHostResult(application, logFile);
        } catch (ReleaseCancelledException exception) {
            markUnstartedHostsQuietly(id, ReleaseStatus.CANCELLED.getValue(), "取消前未开始执行");
            finish(application, resolvedLogFile, ReleaseStatus.CANCELLED.getValue(), null, "发布已取消");
        } catch (ReleaseTimeoutException exception) {
            markUnstartedHostsQuietly(id, ReleaseStatus.NOT_EXECUTED.getValue(),
                    PENDING_REASON_PREFIX + exception.getMessage());
            finish(application, resolvedLogFile, ReleaseStatus.TIMEOUT.getValue(), exception.getMessage(), "发布超时");
        } catch (Exception exception) {
            LOGGER.error("发布执行失败 releaseApplicationId={} executionNo={}", id, application.getExecutionNo(),
                    exception);
            String reason = conciseReason(exception);
            markUnstartedHostsQuietly(id, ReleaseStatus.NOT_EXECUTED.getValue(), PENDING_REASON_PREFIX + reason);
            finish(application, resolvedLogFile, ReleaseStatus.FAILED.getValue(), reason, "发布失败");
        } finally {
            // 收尾资源释放必须独立兜底：Redis 抖动时若让异常抛出线程，
            // 它会覆盖上面刚写入的终态结果，记录就永久停在「执行中」。
            releaseConcurrencyQuietly(application);
        }
    }

    /**
     * 收敛未开始主机的静默版本。
     * 写库失败只记日志，不阻断后续终态写入——主机状态是辅助信息，终态才是记录是否收口的依据。
     *
     * @param releaseApplicationId 发布申请主键
     * @param status 目标状态
     * @param reason 状态说明
     */
    private void markUnstartedHostsQuietly(Long releaseApplicationId, String status, String reason) {
        try {
            markUnstartedHosts(releaseApplicationId, status, reason);
        } catch (RuntimeException exception) {
            LOGGER.error("标记未开始主机失败 releaseApplicationId={} status={}", releaseApplicationId, status,
                    exception);
        }
    }

    /**
     * 静默释放发布锁与取消标记。
     * 两者都是 Redis 操作，网络抖动时极易超时；释放失败最多让锁按 TTL 自然过期，
     * 绝不能影响已经写入的终态，也不能让异常逃出执行线程。
     *
     * @param application 本次执行对应的发布申请
     */
    private void releaseConcurrencyQuietly(ReleaseApplication application) {
        try {
            releaseConcurrencyService.release(application.getApplicationId(), application.getEnvironmentId(),
                    application.getExecutionNo());
        } catch (RuntimeException exception) {
            LOGGER.error("释放发布锁失败，锁将在 TTL 到期后自动释放 releaseApplicationId={} executionNo={}",
                    application.getId(), application.getExecutionNo(), exception);
        }
        try {
            releaseConcurrencyService.clearCancel(application.getExecutionNo());
        } catch (RuntimeException exception) {
            LOGGER.error("清理取消标记失败 releaseApplicationId={} executionNo={}", application.getId(),
                    application.getExecutionNo(), exception);
        }
    }

    /**
     * 输出本次执行的配置摘要,让日志开头即可确认版本、配置、主机范围与执行模式。
     */
    private void appendStartLogs(ReleaseApplication application, ReleaseConfigSnapshot snapshot,
            ReleaseDeployPlan plan, List<ReleaseApplicationHost> hosts, Path logFile) {
        releaseLogService.append(logFile, null, null, "开始执行发布，执行编号 " + application.getExecutionNo()
                + "，版本 " + application.getVersionNo());
        if (ReleaseTaskType.ROLLBACK.getCode().equals(application.getTaskType())) {
            releaseLogService.append(logFile, null, null, "本次为回滚发布，把 "
                    + (application.getRollbackFromVersion() == null ? "目标版本" : application.getRollbackFromVersion())
                    + " 的发布包重新部署到当前主机范围");
        }
        releaseLogService.append(logFile, null, null, "应用 " + application.getApplicationName() + "（"
                + application.getApplicationType() + "） / 环境 " + application.getEnvironmentName()
                + "，发布配置 " + (snapshot.configName() == null ? "-" : snapshot.configName()));
        releaseLogService.append(logFile, null, null, "发布包来源 "
                + PackageSourceType.labelOf(application.getPackageSourceType()) + "，发布包 "
                + (application.getPackageName() == null || application.getPackageName().isBlank()
                        ? "在线构建生成" : application.getPackageName()));
        releaseLogService.append(logFile, null, null, "目标主机 " + hosts.size() + " 台，发布模式 "
                + (plan.maxParallelism() <= 1 ? "串行" : "并行（最大并发 " + plan.maxParallelism() + "）"));
        StringBuilder hostList = new StringBuilder();
        for (ReleaseApplicationHost host : hosts) {
            if (hostList.length() > 0) hostList.append('、');
            hostList.append(host.getHostName()).append('(').append(host.getHostAddress()).append(')');
        }
        releaseLogService.append(logFile, null, null, "主机范围：" + hostList);
    }

    /**
     * 执行前检查:确认目标主机仍然存在且启用,并提前解密凭证以发现密钥缺失或密文损坏。
     */
    private void precheck(List<ReleaseApplicationHost> hosts, Path logFile) {
        for (ReleaseApplicationHost releaseHost : hosts) {
            Host host = hostMapper.selectById(releaseHost.getHostId());
            if (host == null) throw new IllegalStateException("目标主机不存在：" + releaseHost.getHostName());
            if (!Integer.valueOf(1).equals(host.getStatus())) {
                throw new IllegalStateException("目标主机已停用：" + releaseHost.getHostName());
            }
            // 仅解密校验,明文不落盘、不写入日志
            hostSecretCryptoService.decrypt(host.getEncryptedLoginSecret(), host.getLoginSecretIv());
            releaseLogService.append(logFile, releaseHost.getHostAddress(), ReleaseStep.PRECHECK.getCode(),
                    "主机 " + host.getHostName() + "（" + host.getHostAddress() + ":" + host.getSshPort()
                            + "）状态启用，登录凭证解密校验通过");
        }
        releaseLogService.append(logFile, null, ReleaseStep.PRECHECK.getCode(),
                "执行前检查通过，目标主机 " + hosts.size() + " 台");
    }

    /** 记录在线构建步骤的启动说明,非在线打包来源明确标记为跳过拉取代码与打包构建。 */
    private void appendBuildStepIntro(ReleaseApplication application, Path logFile) {
        boolean onlineBuild = PackageSourceType.ONLINE_BUILD.getCode().equals(application.getPackageSourceType());
        if (onlineBuild) {
            releaseLogService.append(logFile, null, ReleaseStep.GIT_CHECKOUT.getCode(),
                    "发布包来源为在线打包，开始创建构建任务；Git 拉取、依赖安装与 Maven 命令输出将以下方 [BUILD] 前缀实时同步");
            return;
        }
        releaseLogService.append(logFile, null, ReleaseStep.BUILD_PACKAGE.getCode(),
                "发布包来源为" + PackageSourceType.labelOf(application.getPackageSourceType())
                        + "，跳过拉取代码与打包构建步骤，直接使用已归档发布包");
    }

    /**
     * 发布前执行关联数据库的未同步脚本。
     * 未关联数据库或 ZIP 包直接跳过；脚本失败只记录日志不抛异常，主机部署照常继续。
     */
    private void executeDatabaseScripts(ReleaseApplication application, ReleaseConfigSnapshot snapshot, Path logFile) {
        if (snapshot == null || snapshot.databaseConfigId() == null
                || "ZIP".equals(application.getApplicationType())) {
            releaseLogService.append(logFile, null, ReleaseStep.DB_MIGRATION.getCode(),
                    "未关联数据库配置或应用类型为 ZIP，跳过数据库脚本步骤");
            return;
        }
        updateStep(application, ReleaseStep.DB_MIGRATION);
        releaseLogService.append(logFile, null, ReleaseStep.DB_MIGRATION.getCode(),
                "进入步骤：执行数据库脚本，数据库配置 " + (snapshot.databaseConfigName() == null
                        ? snapshot.databaseConfigId() : snapshot.databaseConfigName()));
        try {
            DbScriptReleaseResult result = dbScriptExecutionService.executeReleasePending(
                    snapshot.databaseConfigId(), application.getId(), application.getExecutionNo(),
                    line -> releaseLogService.append(logFile, null, ReleaseStep.DB_MIGRATION.getCode(), "[DB] " + line));
            releaseLogService.append(logFile, null, ReleaseStep.DB_MIGRATION.getCode(),
                    "数据库脚本步骤完成：共 " + result.total() + " 条，成功 " + result.successCount()
                            + " 条，失败 " + result.failedCount() + " 条"
                            + (result.failedCount() > 0 ? "，仍继续部署主机" : ""));
            if (result.failedCount() > 0) {
                publishDatabaseScriptMessage(application, result.total(), result.failedCount(),
                        firstFailedScriptReason(result));
            }
        } catch (Exception exception) {
            // 数据库脚本属于发布前增强步骤，异常只记录并提示，不阻断后续主机部署。
            LOGGER.warn("发布触发数据库脚本执行异常 releaseApplicationId={} reason={}", application.getId(),
                    conciseReason(exception));
            releaseLogService.append(logFile, null, ReleaseStep.DB_MIGRATION.getCode(),
                    "数据库脚本步骤异常：" + conciseReason(exception) + "，仍继续部署主机");
            publishDatabaseScriptMessage(application, null, null, conciseReason(exception));
        }
    }

    /**
     * 投递数据库脚本失败消息。脚本失败不阻断主机部署，但必须让人知道，
     * 因此与发布终态消息分开投递；幂等键为 db:{执行编号}，同一执行只留一条。
     *
     * @param application 发布申请快照
     * @param totalCount 本次应执行脚本条数，整体异常时为空
     * @param failedCount 失败脚本条数，整体异常时为空
     * @param summary 失败摘要，未脱敏，由消息渲染器统一脱敏截断
     */
    private void publishDatabaseScriptMessage(ReleaseApplication application, Integer totalCount, Integer failedCount,
            String summary) {
        try {
            messageDispatcher.publishAfterCommit(MessageCommand.builder()
                    .type(MessageType.DB_SCRIPT_FAILED)
                    .dedupKey(MessageType.DB_SCRIPT_FAILED.getDedupPrefix() + ":" + application.getExecutionNo())
                    .businessId(application.getId())
                    .businessNo(application.getExecutionNo())
                    .creatorUserId(application.getCreateUserId())
                    .applicationId(application.getApplicationId())
                    .applicationName(application.getApplicationName())
                    .environmentName(application.getEnvironmentName())
                    .versionNo(application.getVersionNo())
                    .totalCount(totalCount)
                    .failedCount(failedCount)
                    .failureSummary(summary)
                    .build());
        } catch (Exception exception) {
            LOGGER.warn("投递数据库脚本失败消息失败 releaseApplicationId={}", application.getId(), exception);
        }
    }

    /** 取第一条失败脚本的原因作为消息摘要，全部缺失时给出可读的兜底文案。 */
    private String firstFailedScriptReason(DbScriptReleaseResult result) {
        return result.items().stream()
                .filter(item -> "失败".equals(item.status()))
                .map(DbScriptReleaseResult.Item::resultMessage)
                .filter(message -> message != null && !message.isBlank())
                .findFirst()
                .orElse("存在 " + result.failedCount() + " 条脚本执行失败");
    }

    /**
     * 推进全局步骤并写入步骤日志,由发布包解析与主机步骤聚合回调触发。
     * 只在步骤实际变化时更新数据库,避免并行主机重复写同一步骤。
     */
    private void advanceStep(ReleaseApplication application, Path logFile, ReleaseStep step) {
        if (step == null || step.getCode().equals(application.getCurrentStep())) return;
        updateStep(application, step);
        releaseLogService.append(logFile, null, step.getCode(), "进入步骤：" + step.getStepName());
    }

    /**
     * 按发布模式调度主机:串行严格顺序执行,并行不超过计划的最大并发数。
     * 任一主机失败后不再提交未开始主机,已提交主机允许完成当前受控步骤。
     */
    private void dispatch(ReleaseApplication application, ReleaseDeployPlan plan,
            ReleasePackageResolver.ResolvedPackage packageFile, Path logFile, ReleaseTaskGuard guard,
            List<ReleaseApplicationHost> hosts, ReleaseStepTracker tracker) throws Exception {
        int maxParallelism = plan.maxParallelism();
        releaseLogService.append(logFile, null, null,
                "开始调度目标主机 " + hosts.size() + " 台，最大并发 " + maxParallelism
                        + (maxParallelism <= 1 ? "（串行）" : "（并行）"));
        if (maxParallelism <= 1) {
            for (ReleaseApplicationHost releaseHost : hosts) {
                guard.checkAborted();
                deployHost(application, releaseHost, plan, packageFile, logFile, guard, tracker);
            }
            return;
        }
        List<Future<Void>> running = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(maxParallelism, runnable -> {
            Thread thread = new Thread(runnable, "verflow-release-" + application.getExecutionNo());
            thread.setDaemon(true);
            return thread;
        })) {
            for (ReleaseApplicationHost releaseHost : hosts) {
                guard.checkAborted();
                if (running.size() >= maxParallelism) awaitFuture(running.remove(0));
                running.add(executor.submit(() -> {
                    deployHost(application, releaseHost, plan, packageFile, logFile, guard, tracker);
                    return null;
                }));
            }
            for (Future<Void> future : running) awaitFuture(future);
        }
    }

    /** 包装单台主机发布,补充开始与完成日志以及耗时,失败由主机部署服务写入具体原因。 */
    private void deployHost(ReleaseApplication application, ReleaseApplicationHost releaseHost, ReleaseDeployPlan plan,
            ReleasePackageResolver.ResolvedPackage packageFile, Path logFile, ReleaseTaskGuard guard,
            ReleaseStepTracker tracker) {
        releaseLogService.append(logFile, releaseHost.getHostAddress(), null,
                "开始发布主机 " + releaseHost.getHostName());
        long startedAt = System.currentTimeMillis();
        releaseHostDeployService.deploy(application, releaseHost, plan, packageFile, logFile, guard, tracker);
        releaseLogService.append(logFile, releaseHost.getHostAddress(), null,
                "主机 " + releaseHost.getHostName() + " 发布完成，耗时 "
                        + String.format(java.util.Locale.ROOT, "%.1f",
                                (System.currentTimeMillis() - startedAt) / 1000.0) + " 秒");
    }

    /** 等待单个主机发布任务结束,失败原因原样向上抛出以便整体判定失败。 */
    private void awaitFuture(Future<Void> future) throws Exception {
        try {
            future.get();
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("等待主机发布结果时被中断", exception);
        } catch (ExecutionException exception) {
            Throwable cause = exception.getCause();
            if (cause instanceof Exception causeException) throw causeException;
            throw new IllegalStateException(cause);
        }
    }

    /** 汇总主机结果并写入申请终态,任一主机未成功即判定失败。 */
    private void finishByHostResult(ReleaseApplication application, Path logFile) {
        List<ReleaseApplicationHost> hosts = loadHosts(application.getId());
        long successCount = hosts.stream()
                .filter(host -> ReleaseStatus.SUCCESS.getValue().equals(host.getStatus()))
                .count();
        long failedCount = hosts.stream().filter(host -> HOST_FAILURE_STATUSES.contains(host.getStatus())).count();
        long unstartedCount = hosts.size() - successCount - failedCount;
        releaseLogService.append(logFile, null, ReleaseStep.FINISH.getCode(), "主机结果汇总：成功 " + successCount
                + " 台，失败 " + failedCount + " 台，未执行 " + unstartedCount + " 台");
        boolean allSucceeded = successCount == hosts.size();
        if (!allSucceeded) {
            String reason = hosts.stream()
                    .filter(host -> host.getFailureReason() != null && !host.getFailureReason().isBlank())
                    .map(ReleaseApplicationHost::getFailureReason)
                    .findFirst()
                    .orElse("部分目标主机未发布成功");
            finish(application, logFile, ReleaseStatus.FAILED.getValue(), reason, "发布失败");
            return;
        }
        finish(application, logFile, ReleaseStatus.SUCCESS.getValue(), null, "全部目标主机发布完成");
    }

    /**
     * 写入发布终态。
     * 先写日志再更新状态,保证页面看到终态时最后一条日志已经落盘。
     * 写库失败不向上抛出:终态是整条收尾链的最后一环,异常逃出去会让调用方的
     * finally 逻辑跟着中断,记录永久停在「执行中」,只能靠重启恢复兜底。
     */
    private void finish(ReleaseApplication application, Path logFile, String status, String failureReason,
            String message) {
        try {
            releaseLogService.append(logFile, null, ReleaseStep.FINISH.getCode(), message + "，状态=" + status);
        } catch (RuntimeException exception) {
            LOGGER.warn("写入发布结束日志失败 releaseApplicationId={}", application.getId(), exception);
        }
        try {
            ReleaseApplication latest = releaseApplicationMapper.selectById(application.getId());
            if (latest == null) {
                LOGGER.warn("发布申请已不存在，跳过终态写入 releaseApplicationId={}", application.getId());
                return;
            }
            ReleaseApplication update = new ReleaseApplication();
            update.setId(latest.getId());
            update.setStatus(status);
            update.setFailureReason(limitReason(failureReason));
            update.setEndTime(LocalDateTime.now());
            update.setDurationSeconds(latest.getStartTime() == null ? 0
                    : (int) Duration.between(latest.getStartTime(), LocalDateTime.now()).toSeconds());
            // 成功时把当前步骤推进到结果汇总;失败、超时、取消保留失败步骤便于页面定位
            if (ReleaseStatus.SUCCESS.getValue().equals(status)) {
                update.setCurrentStep(ReleaseStep.FINISH.getCode());
            }
            releaseApplicationMapper.updateById(update);
            publishTerminalMessage(latest, update.getDurationSeconds(), status, failureReason);
        } catch (RuntimeException exception) {
            LOGGER.error("写入发布终态失败，记录将停留在执行中，等待启动恢复收敛 releaseApplicationId={} status={}",
                    application.getId(), status, exception);
            appendQuietly(application, ReleaseStep.FINISH.getCode(),
                    "终态写入数据库失败，记录可能停留在执行中：" + exception.getMessage());
            return;
        }
        recordSystemTerminalLog(application, status, failureReason);
    }

    /** 记录发布终态的系统自动日志,操作人固定为「系统」,与用户动作共用 targetId 串联生命周期。 */
    private void recordSystemTerminalLog(ReleaseApplication application, String status, String failureReason) {
        try {
            String desc;
            OperationType type;
            if (ReleaseStatus.SUCCESS.getValue().equals(status)) {
                desc = "发布执行成功";
                type = OperationType.SYSTEM;
            } else if (ReleaseStatus.FAILED.getValue().equals(status)) {
                desc = "发布执行失败";
                type = OperationType.SYSTEM;
            } else if (ReleaseStatus.TIMEOUT.getValue().equals(status)) {
                desc = "发布执行超时";
                type = OperationType.SYSTEM;
            } else if (ReleaseStatus.CANCELLED.getValue().equals(status)) {
                desc = "发布已取消";
                type = OperationType.CANCEL;
            } else {
                return;
            }
            String detail = "执行编号=" + application.getExecutionNo()
                    + "，版本=" + application.getVersionNo()
                    + "，状态=" + status
                    + (failureReason == null || failureReason.isBlank() ? "" : "，原因=" + limitReason(failureReason));
            operationLogService.recordSystem("发布管理", type, desc, "ReleaseApplication",
                    String.valueOf(application.getId()), application.getVersionNo(), detail);
        } catch (Exception exception) {
            LOGGER.warn("记录发布终态操作日志失败 releaseApplicationId={}", application.getId(), exception);
        }
    }

    /**
     * 投递发布终态的站内消息。
     * 一次发布只发一条终态消息,不按主机或步骤拆分;失败类消息带上首台失败主机主键,
     * 前端据此从消息直达执行页的失败位置。消息投递失败只记 WARN,不影响已经写入的终态。
     *
     * @param application 发布申请快照
     * @param durationSeconds 执行耗时,单位秒
     * @param status 最终状态
     * @param failureReason 失败原因,未脱敏,由消息渲染器统一脱敏截断
     */
    private void publishTerminalMessage(ReleaseApplication application, Integer durationSeconds, String status,
            String failureReason) {
        MessageType type;
        if (ReleaseStatus.SUCCESS.getValue().equals(status)) {
            type = MessageType.RELEASE_SUCCESS;
        } else if (ReleaseStatus.FAILED.getValue().equals(status)) {
            type = MessageType.RELEASE_FAILED;
        } else if (ReleaseStatus.TIMEOUT.getValue().equals(status)) {
            type = MessageType.RELEASE_TIMEOUT;
        } else if (ReleaseStatus.CANCELLED.getValue().equals(status)) {
            type = MessageType.RELEASE_CANCELLED;
        } else {
            return;
        }
        try {
            List<ReleaseApplicationHost> hosts = loadHosts(application.getId());
            int failedCount = (int) hosts.stream()
                    .filter(host -> HOST_FAILURE_STATUSES.contains(host.getStatus()))
                    .count();
            messageDispatcher.publishAfterCommit(MessageCommand.builder()
                    .type(type)
                    .dedupKey(buildDedupKey(type, application.getExecutionNo(), application.getId(), status))
                    .businessId(application.getId())
                    .businessNo(application.getExecutionNo())
                    .creatorUserId(application.getCreateUserId())
                    .applicationId(application.getApplicationId())
                    .applicationName(application.getApplicationName())
                    .environmentName(application.getEnvironmentName())
                    .versionNo(application.getVersionNo())
                    .durationSeconds(durationSeconds)
                    .totalCount(hosts.size())
                    .failedCount(failedCount)
                    .failureHostId(firstFailureHostId(hosts))
                    .failureSummary(failureReason)
                    .build());
        } catch (Exception exception) {
            LOGGER.warn("投递发布终态消息失败 releaseApplicationId={} status={}", application.getId(), status,
                    exception);
        }
    }

    /** 取第一台失败主机的物理主机主键,与执行页主机列表的 hostId 一致,用于跳转后高亮该行。 */
    private Long firstFailureHostId(List<ReleaseApplicationHost> hosts) {
        return hosts.stream()
                .filter(host -> HOST_FAILURE_STATUSES.contains(host.getStatus()))
                .map(ReleaseApplicationHost::getHostId)
                .findFirst()
                .orElse(null);
    }

    /**
     * 拼装消息幂等键。正常以执行编号定位一次发布;待排队即取消的记录没有执行编号,
     * 退化为主键,保证同一记录的重复取消仍然只留一条消息。
     */
    private String buildDedupKey(MessageType type, String executionNo, Long businessId, String status) {
        String businessKey = executionNo == null || executionNo.isBlank() ? "id-" + businessId : executionNo;
        return type.getDedupPrefix() + ":" + businessKey + ":" + status;
    }

    /**
     * 标记尚未开始的主机。取消时置为已取消；失败或超时置为未执行并写明原因，
     * 既不能保留“待排队”（发布已终止，不会再排队），也不能标成“失败”（主机根本没有执行）。
     */
    private void markUnstartedHosts(Long releaseApplicationId, String status, String reason) {
        for (ReleaseApplicationHost releaseHost : loadHosts(releaseApplicationId)) {
            if (!ReleaseStatus.WAITING.getValue().equals(releaseHost.getStatus())) continue;
            ReleaseApplicationHost update = new ReleaseApplicationHost();
            update.setId(releaseHost.getId());
            update.setStatus(status);
            update.setFailureReason(limitReason(reason));
            releaseApplicationHostMapper.updateById(update);
        }
    }

    /** 组装取消与整体超时检查点。 */
    private ReleaseTaskGuard createGuard(ReleaseApplication application) {
        long deadline = System.currentTimeMillis() + Duration.ofMinutes(executionTimeoutMinutes).toMillis();
        return () -> {
            if (releaseConcurrencyService.isCancelRequested(application.getExecutionNo())) {
                throw new ReleaseCancelledException();
            }
            if (System.currentTimeMillis() > deadline) {
                throw new ReleaseTimeoutException("发布执行超过 " + executionTimeoutMinutes + " 分钟仍未完成");
            }
        };
    }

    /** 将申请置为执行中,使用条件更新防止并发重复提交。 */
    private void markRunning(ReleaseApplication application, String executionNo) {
        ReleaseApplication update = new ReleaseApplication();
        update.setId(application.getId());
        update.setExecutionNo(executionNo);
        update.setStatus(ReleaseStatus.RUNNING.getValue());
        update.setCurrentStep(ReleaseStep.PRECHECK.getCode());
        update.setStartTime(LocalDateTime.now());
        update.setLogFilePath(releaseLogService.relativeLogPath(logKey(application, executionNo)));
        int changed = releaseApplicationMapper.update(update, Wrappers.<ReleaseApplication>lambdaUpdate()
                .eq(ReleaseApplication::getId, application.getId())
                .eq(ReleaseApplication::getStatus, ReleaseStatus.WAITING.getValue()));
        if (changed == 0) throw new IllegalStateException("发布申请状态已变更，请刷新列表后重试");
        application.setExecutionNo(executionNo);
        application.setStatus(ReleaseStatus.RUNNING.getValue());
        application.setCurrentStep(ReleaseStep.PRECHECK.getCode());
        application.setStartTime(update.getStartTime());
        application.setLogFilePath(update.getLogFilePath());
    }

    /** 日志目录键:优先发布版本号,版本号缺失时回退执行编号。 */
    private String logKey(ReleaseApplication application, String executionNo) {
        return ReleaseLogService.logKey(application.getVersionNo(), executionNo);
    }

    /**
     * 解析发布日志文件:优先使用执行时落库的相对路径,
     * 该路径对版本号命名与升级前的执行编号命名都成立,历史记录因此仍可回看与下载。
     */
    private Path resolveLogFile(ReleaseApplication application) {
        String stored = application.getLogFilePath();
        if (stored != null && !stored.isBlank()) {
            return buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(), stored);
        }
        return releaseLogService.resolveLogFile(logKey(application, application.getExecutionNo()));
    }

    /** 重置目标主机执行字段,保证重复校验时不会残留历史进度。 */
    private void resetHosts(List<ReleaseApplicationHost> hosts) {
        for (ReleaseApplicationHost releaseHost : hosts) {
            ReleaseApplicationHost update = new ReleaseApplicationHost();
            update.setId(releaseHost.getId());
            update.setStatus(ReleaseStatus.WAITING.getValue());
            releaseApplicationHostMapper.updateById(update);
            releaseHost.setStatus(ReleaseStatus.WAITING.getValue());
        }
    }

    /** 更新申请当前全局步骤,只写步骤字段避免覆盖并发更新的计时信息。 */
    private void updateStep(ReleaseApplication application, ReleaseStep step) {
        ReleaseApplication update = new ReleaseApplication();
        update.setId(application.getId());
        update.setCurrentStep(step.getCode());
        releaseApplicationMapper.updateById(update);
        application.setCurrentStep(step.getCode());
    }

    /** 事务提交后再投递异步执行,避免执行线程读到未提交数据。 */
    private void submitAfterCommit(Long id) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            verflowTaskExecutor.execute(() -> executeAsync(id));
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                verflowTaskExecutor.execute(() -> executeAsync(id));
            }
        });
    }

    /** 校验申请处于待执行状态。 */
    private void requireWaiting(ReleaseApplication application) {
        if (!ReleaseStatus.WAITING.getValue().equals(application.getStatus())) {
            throw new IllegalStateException("仅待执行的发布申请可以发起执行，当前状态："
                    + ReleaseStatus.labelOf(application.getStatus()));
        }
    }

    /** 在线打包来源必须保存构建配置与分支,其他来源必须保存可用发布包。 */
    private void ensurePackageSourceReady(ReleaseApplication application) {
        if (PackageSourceType.ONLINE_BUILD.getCode().equals(application.getPackageSourceType())) {
            if (application.getBuildConfigId() == null || application.getBranchName() == null) {
                throw new IllegalArgumentException("在线打包发布缺少构建配置或分支，无法执行");
            }
            return;
        }
        if (application.getPackagePath() == null || application.getPackagePath().isBlank()) {
            throw new IllegalArgumentException("发布申请未保存可用发布包，无法执行");
        }
    }

    /** 同一应用同一环境不允许存在第二个执行中的发布。 */
    private void ensureNoActiveExecution(ReleaseApplication application) {
        Long count = releaseApplicationMapper.selectCount(Wrappers.<ReleaseApplication>lambdaQuery()
                .eq(ReleaseApplication::getApplicationId, application.getApplicationId())
                .eq(ReleaseApplication::getEnvironmentId, application.getEnvironmentId())
                .eq(ReleaseApplication::getStatus, ReleaseStatus.RUNNING.getValue())
                .ne(ReleaseApplication::getId, application.getId()));
        if (count != null && count > 0) {
            throw new IllegalStateException("该应用在当前环境已有执行中的发布，请等待完成后再发起");
        }
    }

    /** 提前构建部署计划以校验发布配置参数,失败时在发起阶段直接返回可读原因。 */
    private void validateDeployPlan(ReleaseApplication application) {
        ReleaseDeployPlan.from(application, readSnapshot(application.getDeploymentConfigSnapshotJson()));
    }

    /** 读取发布配置快照,缺失或格式异常时拒绝执行。 */
    private ReleaseConfigSnapshot readSnapshot(String snapshotJson) {
        if (snapshotJson == null || snapshotJson.isBlank()) {
            throw new IllegalArgumentException("发布申请缺少发布配置快照，无法执行");
        }
        try {
            return objectMapper.readValue(snapshotJson, ReleaseConfigSnapshot.class);
        } catch (JsonProcessingException exception) {
            LOGGER.error("解析发布配置快照失败", exception);
            throw new IllegalArgumentException("发布配置快照无法解析，请重新发起发布申请", exception);
        }
    }

    /** 读取发布申请,不存在时返回可读异常。 */
    private ReleaseApplication getRequired(Long id) {
        ReleaseApplication application = releaseApplicationMapper.selectById(id);
        if (application == null) throw new IllegalArgumentException("发布申请不存在或已删除");
        return application;
    }

    /** 按调度顺序加载目标主机快照。 */
    private List<ReleaseApplicationHost> loadHosts(Long releaseApplicationId) {
        return releaseApplicationHostMapper.selectList(Wrappers.<ReleaseApplicationHost>lambdaQuery()
                .eq(ReleaseApplicationHost::getReleaseApplicationId, releaseApplicationId)
                .orderByAsc(ReleaseApplicationHost::getSortOrder));
    }

    /** 生成全局唯一执行编号,写入申请并作为日志与备份目录名。 */
    private String createExecutionNo() {
        return "REL" + LocalDateTime.now().format(EXECUTION_NO_FORMAT)
                + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase();
    }

    /** 取消流程中写入日志,失败不影响取消结果。 */
    private void appendQuietly(ReleaseApplication application, String stepCode, String message) {
        try {
            releaseLogService.append(resolveLogFile(application), null, stepCode, message);
        } catch (RuntimeException exception) {
            LOGGER.warn("写入执行日志失败 releaseApplicationId={}", application.getId(), exception);
        }
    }

    /** 汇总执行详情,包含步骤进度、主机进度与主机结果统计。 */
    private ReleaseExecutionResponse toResponse(ReleaseApplication application, List<ReleaseApplicationHost> hosts) {
        ReleaseConfigSnapshot snapshot = readSnapshotQuietly(application.getDeploymentConfigSnapshotJson());
        int successHostCount = (int) hosts.stream()
                .filter(host -> ReleaseStatus.SUCCESS.getValue().equals(host.getStatus()))
                .count();
        int failedHostCount = (int) hosts.stream()
                .filter(host -> HOST_FAILURE_STATUSES.contains(host.getStatus()))
                .count();
        List<ReleaseExecutionHostResponse> hostResponses = hosts.stream()
                .map(host -> new ReleaseExecutionHostResponse(host.getHostId(), host.getHostName(),
                        host.getHostAddress(), host.getStatus(), host.getCurrentStep(),
                        ReleaseHostStep.nameOf(host.getCurrentStep()), host.getBackupPath(), host.getFailureReason(),
                        host.getStartTime(), host.getEndTime(), host.getDurationSeconds()))
                .toList();
        return new ReleaseExecutionResponse(application.getId(), application.getVersionNo(),
                application.getTaskType(), application.getRollbackFromVersion(),
                application.getApplicationName(), application.getApplicationType(), application.getEnvironmentName(),
                snapshot == null ? null : snapshot.configName(), application.getPackageName(),
                application.getPackageSourceType(), PackageSourceType.labelOf(application.getPackageSourceType()),
                application.getExecutionNo(), application.getStatus(), application.getCurrentStep(),
                ReleaseStep.nameOf(application.getCurrentStep()), application.getFailureReason(),
                application.getStartTime(), application.getEndTime(), application.getDurationSeconds(), hosts.size(),
                successHostCount, failedHostCount, buildSteps(application),
                dbScriptExecutionService.findByReleaseApplication(application.getId()), hostResponses);
    }

    /** 解析配置快照用于展示配置名称,解析失败不影响详情查询。 */
    private ReleaseConfigSnapshot readSnapshotQuietly(String snapshotJson) {
        if (snapshotJson == null || snapshotJson.isBlank()) return null;
        try {
            return objectMapper.readValue(snapshotJson, ReleaseConfigSnapshot.class);
        } catch (JsonProcessingException exception) {
            LOGGER.warn("解析发布配置快照失败，忽略配置名称展示 message={}", exception.getMessage());
            return null;
        }
    }

    /**
     * 按全局步骤顺序推导各步骤展示状态,并只返回本次发布实际会执行的步骤。
     * ZIP 静态资源不涉及停服、启动与健康检查,非在线打包来源不涉及拉取代码与打包构建,
     * 这些不适用步骤不再进入响应,页面步骤条按应用类型与包来源自适应长度。
     * 数据库脚本步骤即使不适用也保留节点,执行到时显示成功,跳过原因只写日志,避免步骤条突然少一个节点。
     */
    private List<ReleaseExecutionStepResponse> buildSteps(ReleaseApplication application) {
        boolean onlineBuild = PackageSourceType.ONLINE_BUILD.getCode().equals(application.getPackageSourceType());
        boolean zipPackage = "ZIP".equals(application.getApplicationType());
        boolean healthCheckEnabled = healthCheckEnabled(application);
        boolean databaseLinked = databaseLinked(application);
        boolean platformScript = platformScript(application);
        List<ReleaseExecutionStepResponse> steps = new ArrayList<>();
        for (ReleaseStep step : ReleaseStep.values()) {
            // 数据库脚本步骤即使本次不适用也保留在步骤条中,其余不适用步骤不再进入响应
            if (ReleaseStep.DB_MIGRATION != step
                    && isSkippedStep(step, onlineBuild, zipPackage, healthCheckEnabled, databaseLinked, platformScript)) continue;
            steps.add(new ReleaseExecutionStepResponse(step.getCode(), step.getStepName(),
                    resolveStepStatus(application, step, onlineBuild, zipPackage, healthCheckEnabled, databaseLinked,
                            platformScript)));
        }
        return steps;
    }

    /**
     * 推导单个全局步骤的展示状态。
     * 当前步骤之前为成功,当前步骤按申请状态展示;
     * 执行已终止时当前步骤之后(含未执行到的结果汇总)一律返回“未执行”,
     * 避免失败步骤后面夹着灰色待排队步骤、末尾结果汇总却是红色的矛盾展示。
     * 不适用的步骤已由 {@link #buildSteps} 过滤,此处的跳过分支仅作防御。
     * 数据库脚本步骤不参与过滤,未关联时执行到该阶段显示成功,跳过说明只写日志,真实执行阶段不跑脚本。
     */
    private String resolveStepStatus(ReleaseApplication application, ReleaseStep step, boolean onlineBuild,
            boolean zipPackage, boolean healthCheckEnabled, boolean databaseLinked, boolean platformScript) {
        String status = application.getStatus();
        int currentIndex = ReleaseStep.indexOf(application.getCurrentStep());
        boolean waiting = ReleaseStatus.WAITING.getValue().equals(status);
        boolean notStarted = waiting || currentIndex < 0;
        if (isSkippedStep(step, onlineBuild, zipPackage, healthCheckEnabled, databaseLinked, platformScript)) {
            if (notStarted) return "待排队";
            if (step.ordinal() <= currentIndex) {
                // 数据库脚本未关联时节点显示完成，跳过原因只写入执行日志，不在步骤条上暴露
                if (ReleaseStep.DB_MIGRATION == step) return ReleaseStatus.SUCCESS.getValue();
                return "跳过";
            }
            return ReleaseStatus.RUNNING.getValue().equals(status) ? "待排队" : "未执行";
        }
        if (ReleaseStep.FINISH == step) {
            if (ReleaseStatus.RUNNING.getValue().equals(status)) {
                return ReleaseStep.FINISH.ordinal() == currentIndex ? "执行中" : "待排队";
            }
            if (waiting) return "待排队";
            // 汇总只有真正执行到(currentStep 推进到 FINISH)才跟随申请终态,
            // 否则申请已经失败但汇总尚未执行,页面不应把末尾标成红色失败。
            return ReleaseStep.FINISH.ordinal() <= currentIndex ? status : "未执行";
        }
        int index = step.ordinal();
        if (waiting) return "待排队";
        if (ReleaseStatus.RUNNING.getValue().equals(status)) {
            if (currentIndex < 0) return "待排队";
            if (index < currentIndex) return ReleaseStatus.SUCCESS.getValue();
            return index == currentIndex ? ReleaseStatus.RUNNING.getValue() : "待排队";
        }
        if (currentIndex < 0) return status;
        if (index < currentIndex) return ReleaseStatus.SUCCESS.getValue();
        if (index == currentIndex) return status;
        return "未执行";
    }

    /** 判断步骤在本次发布中是否不适用,不适用时页面展示为跳过;数据库脚本节点始终保留在步骤条中。 */
    private boolean isSkippedStep(ReleaseStep step, boolean onlineBuild, boolean zipPackage,
            boolean healthCheckEnabled, boolean databaseLinked, boolean platformScript) {
        if (ReleaseStep.GIT_CHECKOUT == step || ReleaseStep.BUILD_PACKAGE == step) return !onlineBuild;
        if (ReleaseStep.DB_MIGRATION == step) return !databaseLinked;
        if (ReleaseStep.WRITE_SCRIPT == step) return zipPackage || !platformScript;
        // 平台生成的脚本自带先停后启,停止动作并入启动步骤,页面上不再显示独立的停止步骤
        if (ReleaseStep.STOP_SERVICE == step) return zipPackage || platformScript;
        if (ReleaseStep.START_SERVICE == step) return zipPackage;
        if (ReleaseStep.HEALTH_CHECK == step) return zipPackage || !healthCheckEnabled;
        return false;
    }

    /**
     * 判断本次发布是否由平台写入启动脚本。
     * 手工维护模式下不展示「写入部署脚本」步骤,避免给未使用该能力的用户增加一个永远跳过的步骤。
     */
    private boolean platformScript(ReleaseApplication application) {
        if ("ZIP".equals(application.getApplicationType())) return false;
        ReleaseConfigSnapshot snapshot = readSnapshotQuietly(application.getDeploymentConfigSnapshotJson());
        return snapshot != null && Integer.valueOf(1).equals(snapshot.scriptMode())
                && snapshot.startScriptContent() != null && !snapshot.startScriptContent().isBlank();
    }

    /** 发布配置快照关联数据库时展示数据库脚本步骤；ZIP 包固定跳过。 */
    private boolean databaseLinked(ReleaseApplication application) {
        if ("ZIP".equals(application.getApplicationType())) return false;
        ReleaseConfigSnapshot snapshot = readSnapshotQuietly(application.getDeploymentConfigSnapshotJson());
        return snapshot != null && snapshot.databaseConfigId() != null;
    }

    /** 读取配置快照判断是否启用健康检查,解析失败时按未启用处理。 */
    private boolean healthCheckEnabled(ReleaseApplication application) {
        ReleaseConfigSnapshot snapshot = readSnapshotQuietly(application.getDeploymentConfigSnapshotJson());
        if (snapshot == null || snapshot.variables() == null) return false;
        return snapshot.variables().stream()
                .anyMatch(variable -> "healthProtocol".equals(variable.variableKey())
                        && variable.plainValue() != null && !variable.plainValue().isBlank());
    }

    /** 截断失败原因,空白内容统一为 null。 */
    private String limitReason(String reason) {
        if (reason == null || reason.isBlank()) return null;
        return reason.length() <= MAX_REASON_LENGTH ? reason : reason.substring(0, MAX_REASON_LENGTH);
    }

    /** 提取面向用户的脱敏失败摘要。 */
    private String conciseReason(Exception exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) return "发布执行异常，请查看执行日志";
        String singleLine = message.replace('\n', ' ').replace('\r', ' ').trim();
        return singleLine.length() <= MAX_REASON_LENGTH ? singleLine
                : singleLine.substring(0, MAX_REASON_LENGTH);
    }

    /**
     * 可下载的日志文件。
     *
     * @param file 受控日志文件
     * @param fileName 下载时的建议文件名
     */
    public record LogDownload(Path file, String fileName) {
    }
}
