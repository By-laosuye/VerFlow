package com.laosuye.verflow.modules.release.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.support.CurrentUserProvider;
import com.laosuye.verflow.modules.application.entity.Application;
import com.laosuye.verflow.modules.application.service.ApplicationService;
import com.laosuye.verflow.modules.build.entity.BuildArtifact;
import com.laosuye.verflow.modules.build.entity.BuildTask;
import com.laosuye.verflow.modules.build.mapper.BuildArtifactMapper;
import com.laosuye.verflow.modules.build.mapper.BuildTaskMapper;
import com.laosuye.verflow.modules.build.service.BuildTaskService;
import com.laosuye.verflow.modules.build.service.BuildWorkspaceService;
import com.laosuye.verflow.modules.delivery.dto.BuildConfigResponse;
import com.laosuye.verflow.modules.delivery.dto.GitBranchQueryRequest;
import com.laosuye.verflow.modules.delivery.service.BuildConfigService;
import com.laosuye.verflow.modules.delivery.service.GitBranchService;
import com.laosuye.verflow.modules.deployment.dto.DeploymentConfigResponse;
import com.laosuye.verflow.modules.deployment.service.DeploymentConfigService;
import com.laosuye.verflow.modules.environment.entity.Environment;
import com.laosuye.verflow.modules.environment.service.EnvironmentService;
import com.laosuye.verflow.modules.host.entity.Host;
import com.laosuye.verflow.modules.host.mapper.HostMapper;
import com.laosuye.verflow.modules.message.enums.MessageBusinessType;
import com.laosuye.verflow.modules.message.service.MessageCleanupService;
import com.laosuye.verflow.modules.system.service.SysUserService;
import com.laosuye.verflow.modules.release.dto.BranchInspectResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseApplicationBatchDeleteResult;
import com.laosuye.verflow.modules.release.dto.ReleaseApplicationCreateRequest;
import com.laosuye.verflow.modules.release.dto.ReleaseApplicationResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseApplicationUpdateRequest;
import com.laosuye.verflow.modules.release.dto.ReleaseArtifactOptionResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseConfigDriftItem;
import com.laosuye.verflow.modules.release.dto.ReleaseConfigDriftResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseConfigOptionResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseConfigSnapshot;
import com.laosuye.verflow.modules.release.dto.ReleaseCurrentVersionResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseConfigVariableSnapshot;
import com.laosuye.verflow.modules.release.dto.ReleaseHistoryPackageResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseHostConnectionSnapshot;
import com.laosuye.verflow.modules.release.dto.ReleaseHostSnapshotResponse;
import com.laosuye.verflow.modules.release.dto.ReleasePackageSnapshot;
import com.laosuye.verflow.modules.release.entity.ReleaseApplication;
import com.laosuye.verflow.modules.release.entity.ReleaseApplicationHost;
import com.laosuye.verflow.modules.release.enums.PackageSourceType;
import com.laosuye.verflow.modules.release.enums.ReleaseStatus;
import com.laosuye.verflow.modules.release.enums.ReleaseTaskType;
import com.laosuye.verflow.modules.release.mapper.ReleaseApplicationHostMapper;
import com.laosuye.verflow.modules.release.mapper.ReleaseApplicationMapper;
import jakarta.annotation.Resource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 发布申请管理服务,负责申请列表查询、发布包快照解析和待执行申请的保存。
 * 本期只保存申请与快照,不建立 SSH 连接、不创建构建任务、不执行发布。
 *
 * @author laosuye
 */
@Service
public class ReleaseApplicationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReleaseApplicationService.class);
    /** 发布版本号日期前缀格式,同一天内使用递增序号。 */
    private static final DateTimeFormatter VERSION_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");
    /** 版本号生成的最大重试次数,覆盖并发保存导致的版本号唯一索引冲突。 */
    private static final int VERSION_RETRY_COUNT = 3;
    /** 可复用历史包的候选查询与返回上限。 */
    private static final int HISTORY_PACKAGE_LIMIT = 50;
    /** 单次发布可选主机数量上限,与发布配置的主机数量上限保持一致。 */
    private static final int MAX_HOST_COUNT = 20;
    /** Git 分支名称白名单,禁止空格、换行和 Shell 控制字符。 */
    private static final Pattern SAFE_BRANCH_NAME = Pattern.compile("^[A-Za-z0-9._/-]{1,255}$");
    /** 提交标识白名单,只接受 Git 十六进制摘要。 */
    private static final Pattern SAFE_COMMIT_ID = Pattern.compile("^[0-9a-fA-F]{7,64}$");
    /** 构建产物可用状态。 */
    private static final String ARTIFACT_AVAILABLE = "AVAILABLE";
    /** 允许删除关联在线打包任务的终态集合。 */
    private static final List<String> TERMINAL_BUILD_STATUSES = List.of("成功", "失败", "已取消", "超时");

    /** 系统用户服务，用于把创建人主键解析为显示名称。 */
    @Autowired
    private SysUserService sysUserService;

    /** 当前操作用户提供者，条件更新无法触发自动填充时用于补齐审计字段。 */
    @Autowired
    private CurrentUserProvider currentUserProvider;

    /** 发布申请数据访问对象。 */
    @Resource
    private ReleaseApplicationMapper releaseApplicationMapper;
    /** 发布申请目标主机快照数据访问对象。 */
    @Resource
    private ReleaseApplicationHostMapper releaseApplicationHostMapper;
    /** 主机数据访问对象,用于校验发布范围。 */
    @Resource
    private HostMapper hostMapper;
    /** 构建产物数据访问对象,用于复用打包产物。 */
    @Resource
    private BuildArtifactMapper buildArtifactMapper;
    /** 打包任务数据访问对象,删除发布记录时读取关联任务状态。 */
    @Resource
    private BuildTaskMapper buildTaskMapper;
    /** JSON 序列化器,用于生成与解析快照。 */
    @Resource
    private ObjectMapper objectMapper;
    /** 发布配置业务服务,用于读取发布规则与受控参数。 */
    @Autowired
    private DeploymentConfigService deploymentConfigService;
    /** 应用业务服务。 */
    @Autowired
    private ApplicationService applicationService;
    /** 环境业务服务。 */
    @Autowired
    private EnvironmentService environmentService;
    /** 构建配置业务服务,用于校验在线打包来源的构建配置。 */
    @Autowired
    private BuildConfigService buildConfigService;
    /** 发布包受控存储服务。 */
    @Autowired
    private ReleasePackageStorageService releasePackageStorageService;
    /** 打包任务业务服务,删除发布记录时一并清理在线打包产生的任务与制品。 */
    @Autowired
    private BuildTaskService buildTaskService;
    /** 受控目录服务,用于删除执行日志目录与上传包目录。 */
    @Autowired
    private BuildWorkspaceService buildWorkspaceService;
    /** 发布日志服务,删除发布记录时清理日志目录。 */
    @Autowired
    private ReleaseLogService releaseLogService;
    /** 远程分支查询服务,用于在线打包来源选择分支。 */
    @Autowired
    private GitBranchService gitBranchService;
    /** 分支上下文查询服务,一次拉取同时提供最新提交与提交范围。 */
    @Autowired
    private BranchContextService branchContextService;
    /** 消息清理服务,删除发布记录时一并清掉指向该记录的消息,避免消息中心留下死链。 */
    @Autowired
    private MessageCleanupService messageCleanupService;

    /**
     * 按应用、环境、状态分页查询发布申请。
     *
     * @param applicationId 应用主键,可为空
     * @param environmentId 环境主键,可为空
     * @param status 统一任务状态取值,可为空
     * @param pageNo 页码
     * @param pageSize 每页数量
     * @return 发布申请分页结果
     */
    public PageResponse<ReleaseApplicationResponse> page(Long applicationId, Long environmentId, String status,
            long pageNo, long pageSize) {
        Page<ReleaseApplication> page = new Page<>(pageNo, pageSize);
        IPage<ReleaseApplication> result = releaseApplicationMapper.selectPage(page,
                Wrappers.<ReleaseApplication>lambdaQuery()
                        .eq(applicationId != null, ReleaseApplication::getApplicationId, applicationId)
                        .eq(environmentId != null, ReleaseApplication::getEnvironmentId, environmentId)
                        .eq(status != null && !status.isBlank(), ReleaseApplication::getStatus, status)
                        .orderByDesc(ReleaseApplication::getCreateTime)
                        .orderByDesc(ReleaseApplication::getId));
        List<ReleaseApplication> records = result.getRecords();
        Map<Long, List<ReleaseHostSnapshotResponse>> hostSnapshots =
                loadHostSnapshots(records.stream().map(ReleaseApplication::getId).toList());
        Map<Long, String> operatorNames = sysUserService.resolveNames(
                records.stream().map(ReleaseApplication::getCreateUserId).toList());
        List<ReleaseApplicationResponse> responses = records.stream()
                .map(record -> toResponse(record, hostSnapshots.getOrDefault(record.getId(), List.of()),
                        operatorNames.getOrDefault(record.getCreateUserId(), "系统")))
                .toList();
        return new PageResponse<>(responses, result.getTotal(), result.getCurrent(), result.getSize());
    }

    /**
     * 按主键查询单条发布申请,用于编辑页完整回显申请快照。
     *
     * @param id 发布申请主键
     * @return 发布申请详情
     */
    public ReleaseApplicationResponse get(Long id) {
        ReleaseApplication application = releaseApplicationMapper.selectById(id);
        if (application == null) throw new IllegalArgumentException("发布申请不存在或已删除");
        List<ReleaseHostSnapshotResponse> hosts = loadHostSnapshots(List.of(id)).getOrDefault(id, List.of());
        String operatorName = sysUserService.resolveName(application.getCreateUserId());
        return toResponse(application, hosts, operatorName);
    }

    /**
     * 对比发布申请固化的配置快照与当前发布配置，供执行前确认弹窗提示配置漂移。
     * 只做只读比对：不修改申请、不阻断发布，执行链路仍使用提交时的快照，
     * 因为配置改动后临时切换规则会让本次发布行为不可预期。
     *
     * @param id 发布申请主键
     * @return 差异项集合；快照缺失时按无差异处理
     */
    public ReleaseConfigDriftResponse configDrift(Long id) {
        ReleaseApplication application = releaseApplicationMapper.selectById(id);
        if (application == null) throw new IllegalArgumentException("发布申请不存在或已删除");
        ReleaseConfigSnapshot snapshot = readConfigSnapshot(application.getDeploymentConfigSnapshotJson());
        List<ReleaseConfigDriftItem> items = new ArrayList<>();
        // 历史快照解析失败时没有可比对基准，交给页面按「无法比对」静默处理。
        if (snapshot == null) return new ReleaseConfigDriftResponse(id, true, items);

        DeploymentConfigResponse current;
        try {
            current = deploymentConfigService.get(application.getDeploymentConfigId());
        } catch (IllegalArgumentException exception) {
            // 配置被删除后无法给出对照值，只提示本次仍按快照执行。
            items.add(new ReleaseConfigDriftItem("发布配置", snapshot.configName(), "已删除"));
            return new ReleaseConfigDriftResponse(id, false, items);
        }

        if (Integer.valueOf(0).equals(current.status())) {
            items.add(new ReleaseConfigDriftItem("配置状态", "启用", "已停用"));
        }
        if (!Objects.equals(snapshot.databaseConfigId(), current.databaseConfigId())) {
            items.add(new ReleaseConfigDriftItem("关联数据库",
                    databaseConfigLabel(snapshot.databaseConfigId(), snapshot.databaseConfigName()),
                    databaseConfigLabel(current.databaseConfigId(), current.databaseConfigName())));
        }
        if (!Objects.equals(snapshot.hostGroupId(), current.hostGroupId())) {
            items.add(new ReleaseConfigDriftItem("目标主机组", snapshot.hostGroupName(), current.hostGroupName()));
        }
        if (!Objects.equals(snapshot.deploymentMode(), current.deploymentMode())
                || !Objects.equals(snapshot.maxParallelism(), current.maxParallelism())) {
            items.add(new ReleaseConfigDriftItem("发布方式",
                    deploymentModeLabel(snapshot.deploymentMode(), snapshot.maxParallelism()),
                    deploymentModeLabel(current.deploymentMode(), current.maxParallelism())));
        }
        // 平台生成的启动脚本会随参数变化重写，而执行只认快照里的那份文本，必须显式提示。
        String snapshotScript = normalizeScriptText(snapshot.startScriptContent());
        String currentScript = normalizeScriptText(current.startScriptContent());
        if (!snapshotScript.equals(currentScript)) {
            items.add(new ReleaseConfigDriftItem("启动脚本", "提交时的版本", "配置中已改动"));
        }
        return new ReleaseConfigDriftResponse(id, true, items);
    }

    /** 关联数据库展示文案：未关联与名称缺失都给出可读结果。 */
    private String databaseConfigLabel(Long databaseConfigId, String databaseConfigName) {
        if (databaseConfigId == null) return "未关联";
        if (databaseConfigName == null || databaseConfigName.isBlank()) return "配置 ID " + databaseConfigId;
        return databaseConfigName;
    }

    /** 发布方式展示文案：串行固定并行数 1，并行展示实际并行台数。 */
    private String deploymentModeLabel(String deploymentMode, Integer maxParallelism) {
        if (!"PARALLEL".equals(deploymentMode)) return "串行";
        return "并行 " + (maxParallelism == null ? "-" : maxParallelism) + " 台";
    }

    /** 脚本内容统一换行与空白后比较，避免换行符差异造成误报。 */
    private String normalizeScriptText(String scriptContent) {
        if (scriptContent == null) return "";
        return scriptContent.replace("\r\n", "\n").replace('\r', '\n').trim();
    }

    /**
     * 查询指定应用与环境最近一次成功发布的版本，供发布确认弹窗展示当前线上版本。
     * 只读单表查询，口径与首页看板一致；无成功记录时返回空响应，由页面展示占位文案。
     *
     * @param applicationId 应用主键
     * @param environmentId 环境主键
     * @return 最近成功发布的版本号、任务类型与时间；无记录时 versionNo 为空
     */
    public ReleaseCurrentVersionResponse getCurrentOnlineVersion(Long applicationId, Long environmentId) {
        if (applicationId == null || environmentId == null) {
            return ReleaseCurrentVersionResponse.empty();
        }
        ReleaseApplication latest = releaseApplicationMapper.selectOne(Wrappers.<ReleaseApplication>lambdaQuery()
                .eq(ReleaseApplication::getApplicationId, applicationId)
                .eq(ReleaseApplication::getEnvironmentId, environmentId)
                .eq(ReleaseApplication::getStatus, ReleaseStatus.SUCCESS.getValue())
                .orderByDesc(ReleaseApplication::getCreateTime)
                .orderByDesc(ReleaseApplication::getId)
                .last("LIMIT 1"));
        if (latest == null) {
            return ReleaseCurrentVersionResponse.empty();
        }
        return new ReleaseCurrentVersionResponse(latest.getVersionNo(), latest.getTaskType(), latest.getCreateTime());
    }

    /**
     * 保存待执行发布申请;发布配置、主机范围与发布包均在校验后固化快照。
     *
     * @param request 新增发布申请请求
     * @return 保存后的发布申请
     */
    @Transactional(rollbackFor = Exception.class)
    public ReleaseApplicationResponse create(ReleaseApplicationCreateRequest request) {
        PackageSourceType sourceType = PackageSourceType.fromCode(request.packageSourceType());
        DeploymentConfigResponse config = deploymentConfigService.get(request.deploymentConfigId());
        if (!Integer.valueOf(1).equals(config.status())) {
            throw new IllegalArgumentException("发布配置已停用,不能发起新的发布申请");
        }
        Environment environment = environmentService.getRequiredEnvironment(config.environmentId());
        if (!Integer.valueOf(1).equals(environment.getStatus())) {
            throw new IllegalArgumentException("目标环境已停用,不能发起新的发布申请");
        }
        List<Host> hosts = validateSelectedHosts(config, request.hostIds());
        ReleasePackageSnapshot packageSnapshot = resolvePackageSnapshot(sourceType, request, config);
        ReleaseApplication application = insertApplication(request, sourceType, config, environment, packageSnapshot);
        insertApplicationHosts(application.getId(), hosts);
        LOGGER.info("保存发布申请 releaseApplicationId={} versionNo={} packageSourceType={} hostCount={}",
                application.getId(), application.getVersionNo(), sourceType.getCode(), hosts.size());
        return toResponse(application, hosts.stream()
                .map(host -> new ReleaseHostSnapshotResponse(host.getId(), host.getHostName(), host.getHostAddress(), host.getSshPort()))
                .toList(), sysUserService.resolveName(application.getCreateUserId()));
    }

    /**
     * 定时发布场景的创建前置校验:复用新建发布申请的全部规则,但只校验、不落库。
     * 到期触发时仍由 create 再次校验,避免配置在创建之后被改动导致规则失效。
     *
     * @param request 与到期触发时使用的申请请求结构一致
     */
    public void validateForSchedule(ReleaseApplicationCreateRequest request) {
        PackageSourceType sourceType = PackageSourceType.fromCode(request.packageSourceType());
        if (PackageSourceType.ONLINE_BUILD != sourceType) {
            throw new IllegalArgumentException("定时发布仅支持在线打包来源");
        }
        DeploymentConfigResponse config = deploymentConfigService.get(request.deploymentConfigId());
        if (!Integer.valueOf(1).equals(config.status())) {
            throw new IllegalArgumentException("发布配置已停用,不能创建定时发布任务");
        }
        Environment environment = environmentService.getRequiredEnvironment(config.environmentId());
        if (!Integer.valueOf(1).equals(environment.getStatus())) {
            throw new IllegalArgumentException("目标环境已停用,不能创建定时发布任务");
        }
        validateSelectedHosts(config, request.hostIds());
        resolveOnlineBuildSnapshot(request, config);
    }

    /**
     * 修改尚未执行的发布申请:可调整发布范围、说明文本与发布包;发布配置仍使用申请已固化的快照。
     * 发布包字段不传时沿用原包,传入新来源时按新建申请相同的校验规则重新固化包快照。
     * 已开始执行或已终态的记录不可修改,避免执行中读到被改动的范围或包。
     *
     * @param id 发布申请主键
     * @param request 修改请求
     * @return 修改后的发布申请
     */
    @Transactional(rollbackFor = Exception.class)
    public ReleaseApplicationResponse update(Long id, ReleaseApplicationUpdateRequest request) {
        ReleaseApplication application = releaseApplicationMapper.selectById(id);
        if (application == null) throw new IllegalArgumentException("发布申请不存在或已删除");
        if (!ReleaseStatus.WAITING.getValue().equals(application.getStatus())) {
            throw new IllegalStateException("仅待执行的发布申请可以修改，当前状态："
                    + ReleaseStatus.labelOf(application.getStatus()));
        }
        // 修改主机仍需受原发布配置的主机范围约束,配置停用不影响已保存申请的历史快照。
        DeploymentConfigResponse config = deploymentConfigService.get(application.getDeploymentConfigId());
        List<Host> hosts = validateSelectedHosts(config, request.hostIds());
        releaseApplicationHostMapper.delete(Wrappers.<ReleaseApplicationHost>lambdaQuery()
                .eq(ReleaseApplicationHost::getReleaseApplicationId, id));
        insertApplicationHosts(id, hosts);
        // 发布包字段为空表示用户没有换包,继续使用原快照；否则按新来源重新校验并固化。
        String packageSourceType = trimToNull(request.packageSourceType());
        // 换包前记下旧包位置，保存成功后清理不再被引用的独占文件，避免受控目录堆积孤儿包。
        String replacedPackagePath = null;
        String replacedSourceType = null;
        if (packageSourceType != null) {
            replacedPackagePath = application.getPackagePath();
            replacedSourceType = application.getPackageSourceType();
            PackageSourceType sourceType = PackageSourceType.fromCode(packageSourceType);
            ReleaseApplicationCreateRequest packageRequest = new ReleaseApplicationCreateRequest(
                    config.id(), request.hostIds(), packageSourceType,
                    request.artifactId(), request.historyReleaseApplicationId(), request.uploadToken(),
                    request.buildConfigId(), request.branchName(), request.commitId(), request.commitMessage(),
                    request.commitAuthor(), request.commitTime(),
                    request.content(), request.description(), request.rollbackDescription());
            ReleasePackageSnapshot snapshot = resolvePackageSnapshot(sourceType, packageRequest, config);
            applyPackageUpdate(application, request, sourceType, snapshot);
        }
        application.setContent(request.content());
        application.setDescription(request.description());
        application.setRollbackDescription(request.rollbackDescription());
        releaseApplicationMapper.updateById(application);
        // updateById 默认忽略 null 字段：换包来源后旧的 Git/产物快照不会被清掉。
        // 例如在线打包改成上传包时，分支和提交信息会残留，必须显式置空。
        if (packageSourceType != null) {
            releaseApplicationMapper.update(null, Wrappers.<ReleaseApplication>lambdaUpdate()
                    .set(ReleaseApplication::getArtifactId, application.getArtifactId())
                    .set(ReleaseApplication::getBuildConfigId, application.getBuildConfigId())
                    .set(ReleaseApplication::getBranchName, application.getBranchName())
                    .set(ReleaseApplication::getCommitId, application.getCommitId())
                    .set(ReleaseApplication::getCommitMessage, application.getCommitMessage())
                    .set(ReleaseApplication::getCommitAuthor, application.getCommitAuthor())
                    .set(ReleaseApplication::getCommitTime, application.getCommitTime())
                    // 包文件快照同样可能为 null（在线打包尚未生成文件），一并显式写入。
                    .set(ReleaseApplication::getPackageName, application.getPackageName())
                    .set(ReleaseApplication::getPackagePath, application.getPackagePath())
                    .set(ReleaseApplication::getPackageSha256, application.getPackageSha256())
                    // 条件更新不携带实体，自动填充不会执行，这里手动补齐本次操作的审计字段。
                    .set(ReleaseApplication::getUpdateTime, LocalDateTime.now())
                    .set(ReleaseApplication::getUpdateUserId, currentUserProvider.getCurrentUserId())
                    .eq(ReleaseApplication::getId, id));
            // 换包后仍指向同一文件（例如历史包就是原上传包）时不能清理，否则会删掉正在使用的包。
            if (!Objects.equals(replacedPackagePath, application.getPackagePath())) {
                cleanupReplacedPackage(replacedPackagePath, replacedSourceType, id);
            }
        }
        LOGGER.info("修改发布申请 releaseApplicationId={} versionNo={} hostCount={} packageChanged={}",
                application.getId(), application.getVersionNo(), hosts.size(), packageSourceType != null);
        return toResponse(application, hosts.stream()
                .map(host -> new ReleaseHostSnapshotResponse(host.getId(), host.getHostName(), host.getHostAddress(), host.getSshPort()))
                .toList(), sysUserService.resolveName(application.getCreateUserId()));
    }

    /** 把新解析出的发布包快照写回待执行申请,字段清空规则与新建申请保持一致。 */
    private void applyPackageUpdate(ReleaseApplication application, ReleaseApplicationUpdateRequest request,
            PackageSourceType sourceType, ReleasePackageSnapshot snapshot) {
        application.setPackageSourceType(sourceType.getCode());
        application.setArtifactId(PackageSourceType.BUILD_ARTIFACT == sourceType ? request.artifactId() : null);
        application.setBuildConfigId(PackageSourceType.ONLINE_BUILD == sourceType ? request.buildConfigId() : null);
        application.setBranchName(PackageSourceType.ONLINE_BUILD == sourceType ? trimToNull(request.branchName()) : null);
        application.setCommitId(resolveCommitId(request.commitId(), sourceType));
        application.setCommitMessage(PackageSourceType.ONLINE_BUILD == sourceType ? trimToNull(request.commitMessage()) : null);
        application.setCommitAuthor(PackageSourceType.ONLINE_BUILD == sourceType ? trimToNull(request.commitAuthor()) : null);
        application.setCommitTime(PackageSourceType.ONLINE_BUILD == sourceType ? parseCommitTime(request.commitTime()) : null);
        application.setPackageName(snapshot.packageName());
        application.setPackagePath(snapshot.packagePath());
        application.setPackageSize(snapshot.packageSize() == null ? 0L : snapshot.packageSize());
        application.setPackageSha256(snapshot.packageSha256());
    }

    /**
     * 回滚到指定发布记录:把该版本使用的发布包在原有主机范围内重新部署一次。
     * 复用该记录的配置快照、包快照与主机快照生成一条新的待执行记录,
     * 备份、替换、启停与健康检查全部由现有执行链路完成,回滚不引入新的远端操作。
     *
     * @param id 目标发布申请主键,即要回到的那个版本
     * @return 新建的回滚发布申请
     */
    @Transactional(rollbackFor = Exception.class)
    public ReleaseApplicationResponse rollback(Long id) {
        ReleaseApplication target = releaseApplicationMapper.selectById(id);
        if (target == null) throw new IllegalArgumentException("发布申请不存在或已删除");
        if (!ReleaseStatus.SUCCESS.getValue().equals(target.getStatus())) {
            throw new IllegalStateException("仅执行成功的发布记录可以回滚，当前状态："
                    + ReleaseStatus.labelOf(target.getStatus()));
        }
        Environment environment = environmentService.getRequiredEnvironment(target.getEnvironmentId());
        if (!Integer.valueOf(1).equals(environment.getStatus())) {
            throw new IllegalArgumentException("目标环境已停用，无法回滚");
        }
        if (!releasePackageStorageService.exists(target.getPackagePath(), target.getApplicationType())) {
            throw new IllegalArgumentException("该版本的发布包已不存在，无法回滚；请改用新建发布重新上传或选择其他历史包");
        }
        ensureNoRunningRelease(target);
        List<ReleaseApplicationHost> hostSnapshots = releaseApplicationHostMapper.selectList(
                Wrappers.<ReleaseApplicationHost>lambdaQuery()
                        .eq(ReleaseApplicationHost::getReleaseApplicationId, id)
                        .orderByAsc(ReleaseApplicationHost::getSortOrder));
        requireRollbackHosts(hostSnapshots);
        ReleaseApplication application = insertRollbackApplication(target, hostSnapshots);
        LOGGER.info("发起回滚发布 releaseApplicationId={} versionNo={} targetReleaseApplicationId={} "
                        + "targetVersionNo={} hostCount={}", application.getId(), application.getVersionNo(),
                target.getId(), target.getVersionNo(), hostSnapshots.size());
        return toResponse(application, hostSnapshots.stream()
                .map(host -> new ReleaseHostSnapshotResponse(host.getHostId(), host.getHostName(),
                        host.getHostAddress(), host.getSshPort()))
                .toList(), sysUserService.resolveName(application.getCreateUserId()));
    }

    /**
     * 重试一条失败或超时的发布:按原快照生成一条新的待执行记录,由调用方随后发起执行。
     * 包来源按原记录是否已成功归档包分流:能复用则转 HISTORY 避免重复拉取代码打包,
     * 打包阶段失败无包时保留 ONLINE_BUILD 重建。原记录不被修改,审计链保持完整。
     *
     * @param id 失败或超时的发布申请主键
     * @return 新建的待执行发布申请
     */
    @Transactional(rollbackFor = Exception.class)
    public ReleaseApplicationResponse retry(Long id) {
        ReleaseApplication target = releaseApplicationMapper.selectById(id);
        if (target == null) {
            throw new IllegalArgumentException("发布申请不存在或已删除");
        }
        boolean retryable = ReleaseStatus.FAILED.getValue().equals(target.getStatus())
                || ReleaseStatus.TIMEOUT.getValue().equals(target.getStatus());
        if (!retryable) {
            throw new IllegalStateException("仅失败或超时的发布记录可以重试，当前状态："
                    + ReleaseStatus.labelOf(target.getStatus()));
        }
        Environment environment = environmentService.getRequiredEnvironment(target.getEnvironmentId());
        if (!Integer.valueOf(1).equals(environment.getStatus())) {
            throw new IllegalArgumentException("目标环境已停用，无法重试");
        }
        List<ReleaseApplicationHost> hostSnapshots = releaseApplicationHostMapper.selectList(
                Wrappers.<ReleaseApplicationHost>lambdaQuery()
                        .eq(ReleaseApplicationHost::getReleaseApplicationId, id)
                        .orderByAsc(ReleaseApplicationHost::getSortOrder));
        requireRollbackHosts(hostSnapshots);
        ensureNoRunningRelease(target);

        boolean reusePackage = canReusePackage(target);
        ReleaseApplication application = insertRetryApplication(target, hostSnapshots, reusePackage);
        LOGGER.info("重试发布 releaseApplicationId={} versionNo={} targetReleaseApplicationId={} "
                        + "targetVersionNo={} reusePackage={} hostCount={}", application.getId(),
                application.getVersionNo(), target.getId(), target.getVersionNo(), reusePackage, hostSnapshots.size());
        return toResponse(application, hostSnapshots.stream()
                .map(host -> new ReleaseHostSnapshotResponse(host.getHostId(), host.getHostName(),
                        host.getHostAddress(), host.getSshPort()))
                .toList(), sysUserService.resolveName(application.getCreateUserId()));
    }

    /**
     * 判断失败记录是否已成功归档可复用的发布包。
     * 仅当记录回写了包路径、SHA-256 且受控文件仍存在时返回 true；打包阶段失败的记录包路径为空，返回 false。
     * SHA-256 一致性由执行阶段的包解析复核，这里不重复计算大文件哈希。
     */
    private boolean canReusePackage(ReleaseApplication target) {
        if (target.getPackagePath() == null || target.getPackagePath().isBlank()
                || target.getPackageSha256() == null || target.getPackageSha256().isBlank()) {
            return false;
        }
        return releasePackageStorageService.exists(target.getPackagePath(), target.getApplicationType());
    }

    /** 同一应用与环境存在执行中的发布时拒绝回滚与重试,与手工发起执行的互斥规则保持一致。 */
    private void ensureNoRunningRelease(ReleaseApplication target) {
        Long count = releaseApplicationMapper.selectCount(Wrappers.<ReleaseApplication>lambdaQuery()
                .eq(ReleaseApplication::getApplicationId, target.getApplicationId())
                .eq(ReleaseApplication::getEnvironmentId, target.getEnvironmentId())
                .eq(ReleaseApplication::getStatus, ReleaseStatus.RUNNING.getValue()));
        if (count != null && count > 0) {
            throw new IllegalStateException("该应用在当前环境已有执行中的发布，请等待完成后再操作");
        }
    }

    /** 回滚/重试主机沿用目标记录的主机快照,主机被删除或停用时不生成新记录。 */
    private void requireRollbackHosts(List<ReleaseApplicationHost> hostSnapshots) {
        if (hostSnapshots.isEmpty()) throw new IllegalArgumentException("该发布记录未保存目标主机，无法回滚");
        List<Long> hostIds = hostSnapshots.stream().map(ReleaseApplicationHost::getHostId)
                .filter(Objects::nonNull).distinct().toList();
        Map<Long, Host> hostMap = hostIds.isEmpty() ? Map.of()
                : hostMapper.selectBatchIds(hostIds).stream()
                        .collect(Collectors.toMap(Host::getId, Function.identity()));
        List<String> missing = new ArrayList<>();
        List<String> disabled = new ArrayList<>();
        for (ReleaseApplicationHost snapshot : hostSnapshots) {
            Host host = hostMap.get(snapshot.getHostId());
            if (host == null) {
                missing.add(snapshot.getHostName());
            } else if (!Integer.valueOf(1).equals(host.getStatus())) {
                disabled.add(host.getHostName());
            }
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("目标主机已删除，无法继续：" + String.join("、", missing));
        }
        if (!disabled.isEmpty()) {
            throw new IllegalArgumentException("目标主机已停用，无法继续：" + String.join("、", disabled));
        }
    }

    /** 生成并保存回滚申请,版本号冲突时重新生成,最多重试固定次数。 */
    private ReleaseApplication insertRollbackApplication(ReleaseApplication target,
            List<ReleaseApplicationHost> hostSnapshots) {
        String versionPrefix = LocalDate.now().format(VERSION_DATE_FORMAT);
        for (int attempt = 1; attempt <= VERSION_RETRY_COUNT; attempt++) {
            String versionNo = nextVersionNo(versionPrefix);
            ReleaseApplication application = buildRollbackApplication(target, versionNo);
            try {
                releaseApplicationMapper.insert(application);
                insertRollbackHosts(application.getId(), hostSnapshots);
                return application;
            } catch (DuplicateKeyException exception) {
                LOGGER.warn("回滚发布版本号冲突,重新生成 versionNo={} attempt={}", versionNo, attempt);
            }
        }
        throw new IllegalStateException("发布版本号生成冲突,请稍后重试");
    }

    /** 以目标记录的快照构建回滚申请:配置、发布包与说明全部沿用历史值,不读取当前发布配置。 */
    private ReleaseApplication buildRollbackApplication(ReleaseApplication target, String versionNo) {
        ReleaseApplication application = new ReleaseApplication();
        application.setVersionNo(versionNo);
        application.setTaskType(ReleaseTaskType.ROLLBACK.getCode());
        // 记录被回滚的目标,便于列表与执行页标注"回滚至 X";包与配置直接沿用目标记录快照
        application.setRollbackFromId(target.getId());
        application.setRollbackFromVersion(target.getVersionNo());
        application.setApplicationId(target.getApplicationId());
        application.setApplicationName(target.getApplicationName());
        application.setApplicationType(target.getApplicationType());
        application.setEnvironmentId(target.getEnvironmentId());
        application.setEnvironmentName(target.getEnvironmentName());
        application.setDeploymentConfigId(target.getDeploymentConfigId());
        application.setDeploymentConfigSnapshotJson(target.getDeploymentConfigSnapshotJson());
        // 回滚复用历史包,包内容与校验值直接沿用,执行前会再次校验文件是否仍然存在
        application.setPackageSourceType(PackageSourceType.HISTORY.getCode());
        application.setPackageName(target.getPackageName());
        application.setPackagePath(target.getPackagePath());
        application.setPackageSize(target.getPackageSize() == null ? 0L : target.getPackageSize());
        application.setPackageSha256(target.getPackageSha256());
        application.setStatus(ReleaseStatus.WAITING.getValue());
        application.setContent(target.getContent());
        application.setDescription("回滚至 " + target.getVersionNo());
        application.setRollbackDescription(target.getRollbackDescription());
        return application;
    }

    /**
     * 生成并保存重试申请,版本号冲突时重新生成,最多重试固定次数。
     *
     * @param target       失败或超时的原发布记录
     * @param hostSnapshots 原记录的主机快照
     * @param reusePackage 是否复用原记录已归档的发布包
     * @return 新建的待执行申请
     */
    private ReleaseApplication insertRetryApplication(ReleaseApplication target,
            List<ReleaseApplicationHost> hostSnapshots, boolean reusePackage) {
        String versionPrefix = LocalDate.now().format(VERSION_DATE_FORMAT);
        for (int attempt = 1; attempt <= VERSION_RETRY_COUNT; attempt++) {
            String versionNo = nextVersionNo(versionPrefix);
            ReleaseApplication application = buildRetryApplication(target, versionNo, reusePackage);
            try {
                releaseApplicationMapper.insert(application);
                insertRollbackHosts(application.getId(), hostSnapshots);
                return application;
            } catch (DuplicateKeyException exception) {
                LOGGER.warn("重试发布版本号冲突,重新生成 versionNo={} attempt={}", versionNo, attempt);
            }
        }
        throw new IllegalStateException("发布版本号生成冲突，请稍后重试");
    }

    /**
     * 以原记录的快照构建重试申请:任务类型保持常规发布,不占用回滚字段。
     * 能复用包时转为 HISTORY 来源并复制包快照,避免重复拉取代码打包;
     * 否则保留 ONLINE_BUILD 来源并复制构建配置与分支/提交快照,执行时重建。
     */
    private ReleaseApplication buildRetryApplication(ReleaseApplication target, String versionNo,
            boolean reusePackage) {
        ReleaseApplication application = new ReleaseApplication();
        application.setVersionNo(versionNo);
        application.setTaskType(ReleaseTaskType.DEPLOY.getCode());
        application.setApplicationId(target.getApplicationId());
        application.setApplicationName(target.getApplicationName());
        application.setApplicationType(target.getApplicationType());
        application.setEnvironmentId(target.getEnvironmentId());
        application.setEnvironmentName(target.getEnvironmentName());
        application.setDeploymentConfigId(target.getDeploymentConfigId());
        application.setDeploymentConfigSnapshotJson(target.getDeploymentConfigSnapshotJson());
        application.setStatus(ReleaseStatus.WAITING.getValue());
        application.setContent(target.getContent());
        application.setDescription("重试自 " + target.getVersionNo()
                + (target.getDescription() == null || target.getDescription().isBlank()
                        ? "" : "；" + target.getDescription()));
        application.setRollbackDescription(target.getRollbackDescription());
        if (reusePackage) {
            // 已有可复用归档包：转为历史包来源,执行时跳过拉代码与在线构建。
            application.setPackageSourceType(PackageSourceType.HISTORY.getCode());
            application.setPackageName(target.getPackageName());
            application.setPackagePath(target.getPackagePath());
            application.setPackageSize(target.getPackageSize() == null ? 0L : target.getPackageSize());
            application.setPackageSha256(target.getPackageSha256());
        } else {
            // 原记录是打包阶段失败的在线打包:保留原来源与构建快照,执行时重新构建。
            application.setPackageSourceType(target.getPackageSourceType());
            application.setBuildConfigId(target.getBuildConfigId());
            application.setBranchName(target.getBranchName());
            application.setCommitId(target.getCommitId());
            application.setCommitMessage(target.getCommitMessage());
            application.setCommitAuthor(target.getCommitAuthor());
            application.setCommitTime(target.getCommitTime());
            application.setArtifactId(target.getArtifactId());
        }
        return application;
    }

    /** 复制目标记录的主机快照,保持原有调度顺序,执行状态重置为待排队。 */
    private void insertRollbackHosts(Long releaseApplicationId, List<ReleaseApplicationHost> hostSnapshots) {
        for (ReleaseApplicationHost source : hostSnapshots) {
            ReleaseApplicationHost snapshot = new ReleaseApplicationHost();
            snapshot.setReleaseApplicationId(releaseApplicationId);
            snapshot.setHostId(source.getHostId());
            snapshot.setHostName(source.getHostName());
            snapshot.setHostAddress(source.getHostAddress());
            snapshot.setSshPort(source.getSshPort());
            snapshot.setHostSnapshotJson(source.getHostSnapshotJson());
            snapshot.setSortOrder(source.getSortOrder());
            releaseApplicationHostMapper.insert(snapshot);
        }
    }

    /**
     * 删除发布记录,并清理该记录产生的全部受控文件与消息。
     * 清理范围包括执行日志目录、上传包目录、在线打包任务及其制品;
     * 复用型发布包为其他申请共享,仅在确认无其他引用时删除,避免破坏历史发布的可追溯性。
     * 消息中心里指向该记录的消息会一并逻辑删除,否则点开只能得到「记录不存在」。
     * 执行中的发布不允许删除,必须先取消并等待执行器收敛。
     *
     * @param id 发布申请主键
     */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        ReleaseApplication application = releaseApplicationMapper.selectById(id);
        if (application == null) throw new IllegalArgumentException("发布申请不存在或已删除");
        if (ReleaseStatus.RUNNING.getValue().equals(application.getStatus())) {
            throw new IllegalStateException("发布正在执行中，不能删除；请先取消并等待执行结束后再删除");
        }
        // 先校验关联打包任务状态,再按“日志 → 发布包 → 打包任务”顺序清理文件;
        // 所有文件清理都可重复执行,中途失败重试即可继续收敛
        BuildTask buildTask = requireDeletableBuildTask(application);
        cleanupExecutionLogs(application);
        cleanupPackageFiles(application);
        deleteBuildTask(buildTask, application.getId());
        releaseApplicationHostMapper.delete(Wrappers.<ReleaseApplicationHost>lambdaQuery()
                .eq(ReleaseApplicationHost::getReleaseApplicationId, id));
        // 消息带业务主键,记录删除后点进去只会报不存在,这里一并清理;
        // 数据库脚本失败消息的业务类型是 DB_SCRIPT,但主键与执行编号同样指向本次发布,需要一起清
        messageCleanupService.deleteByBusiness(MessageBusinessType.RELEASE_APPLICATION, id,
                application.getExecutionNo());
        messageCleanupService.deleteByBusiness(MessageBusinessType.DB_SCRIPT, id, application.getExecutionNo());
        releaseApplicationMapper.deleteById(id);
        LOGGER.info("删除发布申请 releaseApplicationId={} executionNo={} packageSourceType={}", id,
                application.getExecutionNo(), application.getPackageSourceType());
    }

    /**
     * 批量删除发布记录,逐条复用单条删除逻辑并逐条返回结果。
     *
     * <p>单条失败不会中断其余记录:执行中、打包任务未结束、文件被占用等原因都只在对应条目上返回,
     * 由页面提示用户单独重试。清理动作本身可重复执行,因此失败项重试后仍能收敛。
     * 已被他人删除的记录按成功处理,避免批量操作出现无意义的失败噪音。</p>
     *
     * @param ids 发布申请主键列表,调用方已做非空与数量校验
     * @return 逐条删除结果与成功/失败汇总
     */
    public ReleaseApplicationBatchDeleteResult deleteBatch(List<Long> ids) {
        // 去重保持提交顺序,避免重复点击或多选残留导致同一条记录被删两次
        List<Long> distinctIds = ids.stream().filter(Objects::nonNull).distinct().toList();
        List<ReleaseApplicationBatchDeleteResult.Item> items = new ArrayList<>(distinctIds.size());
        int successCount = 0;
        int failedCount = 0;
        for (Long id : distinctIds) {
            ReleaseApplication application = releaseApplicationMapper.selectById(id);
            if (application == null) {
                items.add(new ReleaseApplicationBatchDeleteResult.Item(id, null, true, "记录已不存在"));
                successCount++;
                continue;
            }
            try {
                delete(id);
                items.add(new ReleaseApplicationBatchDeleteResult.Item(id, application.getVersionNo(), true, "已删除"));
                successCount++;
            } catch (RuntimeException exception) {
                // 单条失败保留完整堆栈便于定位,并把原因回传页面,不中断后续记录
                LOGGER.warn("批量删除发布记录失败 releaseApplicationId={} versionNo={} message={}",
                        id, application.getVersionNo(), exception.getMessage(), exception);
                items.add(new ReleaseApplicationBatchDeleteResult.Item(id, application.getVersionNo(), false, exception.getMessage()));
                failedCount++;
            }
        }
        LOGGER.info("批量删除发布记录完成 total={} successCount={} failedCount={}",
                distinctIds.size(), successCount, failedCount);
        return new ReleaseApplicationBatchDeleteResult(distinctIds.size(), successCount, failedCount, items);
    }

    /**
     * 解析本次发布实际使用的发布包文件,用于执行页按主机下载该包留档。
     * 在线打包来源在制品生成前没有可下载文件,文件被清理后同样给出可读提示。
     *
     * @param id 发布申请主键
     * @return 受控发布包文件与下载文件名
     */
    public PackageDownload resolvePackageDownload(Long id) {
        ReleaseApplication application = releaseApplicationMapper.selectById(id);
        if (application == null) throw new IllegalArgumentException("发布申请不存在或已删除");
        String packagePath = application.getPackagePath();
        if (packagePath == null || packagePath.isBlank()) {
            throw new IllegalStateException("本次发布尚未生成发布包，请等待打包完成后再下载");
        }
        Path file = releasePackageStorageService.resolveControlledFile(packagePath);
        if (!Files.isRegularFile(file)) {
            throw new IllegalStateException("发布包文件已不存在，可能已被清理");
        }
        return new PackageDownload(file, packageDownloadName(application, file));
    }

    /** 生成下载文件名:版本号 + 原始包名,便于本地按版本归档,并剔除路径分隔符等非法字符。 */
    private String packageDownloadName(ReleaseApplication application, Path file) {
        String name = application.getPackageName();
        if (name == null || name.isBlank()) name = file.getFileName().toString();
        name = name.replace('\\', '/');
        int separator = name.lastIndexOf('/');
        if (separator >= 0) name = name.substring(separator + 1);
        name = name.replaceAll("[\\p{Cntrl}\"<>|:*?]", "-").trim();
        if (name.isEmpty()) name = "package";
        String versionNo = application.getVersionNo();
        return versionNo == null || versionNo.isBlank() ? name : versionNo.trim() + "-" + name;
    }

    /** 发布包下载结果,fileName 仅用于响应头,file 限定在受控构建根目录内。 */
    public record PackageDownload(Path file, String fileName) {
    }

    /** 删除本次执行的日志目录,包含发布日志与归档的构建日志,同时兼容历史执行编号目录。 */
    private void cleanupExecutionLogs(ReleaseApplication application) {
        if ((application.getVersionNo() == null || application.getVersionNo().isBlank())
                && (application.getExecutionNo() == null || application.getExecutionNo().isBlank())) {
            return;
        }
        try {
            releaseLogService.deleteApplicationLogs(application.getVersionNo(), application.getExecutionNo());
        } catch (IOException exception) {
            throw new IllegalStateException("执行日志目录被占用，请关闭占用该目录的程序后重试删除", exception);
        }
    }

    /** 校验关联在线打包任务已进入终态,未进入终态时拒绝删除。 */
    private BuildTask requireDeletableBuildTask(ReleaseApplication application) {
        if (application.getBuildTaskId() == null) return null;
        BuildTask task = buildTaskMapper.selectById(application.getBuildTaskId());
        if (task == null) return null;
        if (!TERMINAL_BUILD_STATUSES.contains(task.getStatus())) {
            throw new IllegalStateException("关联的在线打包任务仍在执行，请等待其结束后再删除发布记录");
        }
        return task;
    }

    /**
     * 删除在线打包任务:包含任务记录、构建工作目录、制品记录与制品文件。
     * 制品若仍被其他发布记录引用,则保留任务与制品,只删除本次发布记录本身,避免破坏历史发布。
     */
    private void deleteBuildTask(BuildTask task, Long releaseApplicationId) {
        if (task == null) return;
        boolean referenced = buildArtifactMapper.selectList(Wrappers.<BuildArtifact>lambdaQuery()
                        .eq(BuildArtifact::getBuildTaskId, task.getId()))
                .stream()
                .anyMatch(artifact -> referencedByOtherApplications(artifact.getStoragePath(), releaseApplicationId));
        if (referenced) {
            LOGGER.info("打包制品仍被其他发布记录引用,保留打包任务 packageTaskId={} releaseApplicationId={}",
                    task.getId(), releaseApplicationId);
            return;
        }
        try {
            buildTaskService.delete(task.getId());
        } catch (IOException exception) {
            throw new IllegalStateException("打包工作目录被占用，请关闭占用该目录的程序后重试删除", exception);
        }
    }

    /** 判断发布包是否仍被除当前记录之外的其他发布申请引用。 */
    private boolean referencedByOtherApplications(String packagePath, Long releaseApplicationId) {
        if (packagePath == null || packagePath.isBlank()) return false;
        Long count = releaseApplicationMapper.selectCount(Wrappers.<ReleaseApplication>lambdaQuery()
                .eq(ReleaseApplication::getPackagePath, packagePath)
                .ne(ReleaseApplication::getId, releaseApplicationId));
        return count != null && count > 0;
    }

    /** 删除本申请独占的发布包文件:上传包目录,以及无其他申请引用的打包产物。 */
    private void cleanupPackageFiles(ReleaseApplication application) {
        String packagePath = application.getPackagePath();
        if (packagePath == null || packagePath.isBlank()) return;
        if (PackageSourceType.UPLOAD.getCode().equals(application.getPackageSourceType())) {
            deleteUploadDirectory(packagePath);
            return;
        }
        if (!PackageSourceType.BUILD_ARTIFACT.getCode().equals(application.getPackageSourceType())) return;
        if (referencedByOtherApplications(packagePath, application.getId())) {
            LOGGER.info("打包产物仍被其他发布申请引用,保留共享文件 packagePath={}", packagePath);
            return;
        }
        try {
            Files.deleteIfExists(releasePackageStorageService.resolveControlledFile(packagePath));
        } catch (IOException exception) {
            throw new IllegalStateException("打包产物文件被占用，请稍后重试删除", exception);
        }
        if (application.getArtifactId() != null) buildArtifactMapper.deleteById(application.getArtifactId());
    }

    /**
     * 换包后清理旧上传包所在的受控目录。上传包目录由一次上传独占,换来源后不再被引用即可删除；
     * 若仍被其他申请作为历史包引用则保留。打包产物由构建任务管理,换来源时不删除,避免影响产物复用。
     * 清理失败不影响换包结果,仅记录日志。
     */
    private void cleanupReplacedPackage(String packagePath, String sourceType, Long currentId) {
        if (packagePath == null || packagePath.isBlank()) return;
        if (!PackageSourceType.UPLOAD.getCode().equals(sourceType)) return;
        if (referencedByOtherApplications(packagePath, currentId)) {
            LOGGER.info("换包后原上传包仍被其他申请引用,保留文件 packagePath={}", packagePath);
            return;
        }
        try {
            deleteUploadDirectory(packagePath);
            LOGGER.info("换包后清理原上传包 packagePath={}", packagePath);
        } catch (RuntimeException exception) {
            // deleteUploadDirectory 把 IO 失败包装成 IllegalStateException；清理失败不影响已完成的换包。
            LOGGER.warn("换包后清理原上传包失败 packagePath={} message={}", packagePath, exception.getMessage());
        }
    }

    /** 删除上传包所在的受控目录,该目录只由一次上传使用。 */
    private void deleteUploadDirectory(String packagePath) {
        Path payload = releasePackageStorageService.resolveControlledFile(packagePath);
        Path directory = payload.getParent();
        if (directory == null) return;
        try {
            buildWorkspaceService.deleteRecursively(directory);
        } catch (IOException exception) {
            throw new IllegalStateException("上传包文件被占用，请稍后重试删除", exception);
        }
    }

    /**
     * 查询新建发布申请可选的发布配置级联选项,只返回启用配置且存在可用主机的记录。
     *
     * @return 发布配置级联选项
     */
    public List<ReleaseConfigOptionResponse> listConfigOptions() {
        return releaseApplicationMapper.selectEnabledConfigOptions().stream()
                .filter(option -> option.enabledHostCount() != null && option.enabledHostCount() > 0)
                .toList();
    }

    /**
     * 查询发布配置已关联且处于启用状态的主机,作为新建申请时的默认发布范围。
     *
     * @param deploymentConfigId 发布配置主键
     * @return 可选择的发布主机快照
     */
    public List<ReleaseHostSnapshotResponse> listConfigHosts(Long deploymentConfigId) {
        if (deploymentConfigId == null) throw new IllegalArgumentException("请先选择发布配置");
        DeploymentConfigResponse config = deploymentConfigService.get(deploymentConfigId);
        List<Long> hostIds = config.hosts().stream().map(host -> host.id()).toList();
        if (hostIds.isEmpty()) return List.of();
        return hostMapper.selectBatchIds(hostIds).stream()
                .filter(host -> Integer.valueOf(1).equals(host.getStatus()))
                .sorted(Comparator.comparing(Host::getId))
                .map(host -> new ReleaseHostSnapshotResponse(host.getId(), host.getHostName(), host.getHostAddress(),
                        host.getSshPort()))
                .toList();
    }

    /**
     * 查询当前应用与环境可复用的打包产物。
     *
     * @param applicationId 应用主键
     * @param environmentId 环境主键
     * @return 打包产物选项,按构建完成时间倒序
     */
    public List<ReleaseArtifactOptionResponse> listArtifactOptions(Long applicationId, Long environmentId) {
        Application application = requireApplication(applicationId);
        requireEnvironment(environmentId);
        return releaseApplicationMapper.selectArtifactOptions(applicationId, environmentId, application.getApplicationType());
    }

    /**
     * 查询当前应用与环境可复用的历史发布包,同一校验值只保留最近一次发布记录。
     *
     * @param applicationId 应用主键
     * @param environmentId 环境主键
     * @return 历史发布包选项,按发布时间倒序
     */
    public List<ReleaseHistoryPackageResponse> listHistoryPackages(Long applicationId, Long environmentId) {
        Application application = requireApplication(applicationId);
        requireEnvironment(environmentId);
        Page<ReleaseApplication> queryPage = new Page<>(1, HISTORY_PACKAGE_LIMIT);
        IPage<ReleaseApplication> result = releaseApplicationMapper.selectPage(queryPage,
                Wrappers.<ReleaseApplication>lambdaQuery()
                        .eq(ReleaseApplication::getApplicationId, applicationId)
                        .eq(ReleaseApplication::getEnvironmentId, environmentId)
                        // 未执行（待排队）的申请不作为历史包候选；已进入执行流程的包均可复用。
                        .ne(ReleaseApplication::getStatus, ReleaseStatus.WAITING.getValue())
                        .isNotNull(ReleaseApplication::getPackageSha256)
                        .orderByDesc(ReleaseApplication::getCreateTime)
                        .orderByDesc(ReleaseApplication::getId));
        Set<String> distinctDigests = new HashSet<>();
        List<ReleaseHistoryPackageResponse> options = new ArrayList<>();
        for (ReleaseApplication candidate : result.getRecords()) {
            if (!distinctDigests.add(candidate.getPackageSha256())) continue;
            if (!releasePackageStorageService.exists(candidate.getPackagePath(), application.getApplicationType())) continue;
            options.add(new ReleaseHistoryPackageResponse(candidate.getId(), candidate.getVersionNo(),
                    candidate.getPackageName(), candidate.getPackageSize(), candidate.getPackageSha256(),
                    candidate.getPackageSourceType(), PackageSourceType.labelOf(candidate.getPackageSourceType()),
                    candidate.getCreateTime()));
            if (options.size() >= HISTORY_PACKAGE_LIMIT) break;
        }
        return options;
    }

    /**
     * 查询指定构建配置对应的远程分支,供在线打包来源选择。
     *
     * @param buildConfigId 构建配置主键
     * @return 远程分支名称集合
     */
    public List<String> listBuildConfigBranches(Long buildConfigId) {
        BuildConfigResponse buildConfig = getEnabledBuildConfig(buildConfigId);
        return gitBranchService.listBranches(
                new GitBranchQueryRequest(buildConfig.repositoryUrl(), buildConfig.gitCredentialId()))
                .branches();
    }

    /**
     * 查询构建配置指定分支的上下文：最新一次提交与提交范围概况。
     * 只读取仓库信息，不创建构建任务；页面据此确认发布内容并生成发布说明。
     *
     * @param buildConfigId 构建配置主键
     * @param branchName 分支名称
     * @return 最新提交与提交范围概况
     */
    public BranchInspectResponse getBuildConfigBranchContext(Long buildConfigId, String branchName) {
        BranchInspectResult context = branchContextService.inspect(buildConfigId, branchName);
        GitCommitRange range = context.range();
        return new BranchInspectResponse(context.commit(), range.commitCount(), range.baseCommitId(),
                range.baseResolved(), range.warning());
    }

    /** 获取启用状态的构建配置，避免在线打包读取已停用配置的仓库和凭证。 */
    private BuildConfigResponse getEnabledBuildConfig(Long buildConfigId) {
        if (buildConfigId == null) throw new IllegalArgumentException("请选择在线打包使用的构建配置");
        BuildConfigResponse buildConfig = buildConfigService.get(buildConfigId);
        if (!Integer.valueOf(1).equals(buildConfig.status())) {
            throw new IllegalArgumentException("构建配置已停用，请选择启用状态的构建配置");
        }
        return buildConfig;
    }

    /** 校验应用存在,避免空主键进入后续查询。 */
    private Application requireApplication(Long applicationId) {
        if (applicationId == null) throw new IllegalArgumentException("请先选择发布配置以确定应用");
        return applicationService.getRequiredApplication(applicationId);
    }

    /** 校验环境存在,避免空主键进入后续查询。 */
    private Environment requireEnvironment(Long environmentId) {
        if (environmentId == null) throw new IllegalArgumentException("请先选择发布配置以确定环境");
        return environmentService.getRequiredEnvironment(environmentId);
    }

    /** 校验发布主机在发布配置范围内且处于启用状态,并按前端选择顺序返回。 */
    private List<Host> validateSelectedHosts(DeploymentConfigResponse config, List<Long> hostIds) {
        if (hostIds == null || hostIds.isEmpty()) throw new IllegalArgumentException("请至少选择一台发布主机");
        List<Long> distinctHostIds = hostIds.stream().filter(Objects::nonNull).distinct().toList();
        if (distinctHostIds.size() != hostIds.size()) throw new IllegalArgumentException("发布主机不能重复选择");
        if (distinctHostIds.size() > MAX_HOST_COUNT) {
            throw new IllegalArgumentException("单次发布的选中主机不能超过" + MAX_HOST_COUNT + "台");
        }
        List<Host> hosts = hostMapper.selectBatchIds(distinctHostIds);
        if (hosts.size() != distinctHostIds.size()) throw new IllegalArgumentException("选择的主机不存在或已删除");
        Set<Long> allowedHostIds = config.hosts().stream().map(host -> host.id()).collect(Collectors.toSet());
        for (Host host : hosts) {
            if (!Integer.valueOf(1).equals(host.getStatus())) {
                throw new IllegalArgumentException("发布主机已停用:" + host.getHostName());
            }
            if (!allowedHostIds.contains(host.getId())) {
                throw new IllegalArgumentException("发布主机必须在发布配置已关联的主机范围内:" + host.getHostName());
            }
        }
        Map<Long, Host> hostMap = hosts.stream().collect(Collectors.toMap(Host::getId, Function.identity()));
        return distinctHostIds.stream().map(hostMap::get).toList();
    }

    /** 按发布包来源解析并校验发布包快照。 */
    private ReleasePackageSnapshot resolvePackageSnapshot(PackageSourceType sourceType,
            ReleaseApplicationCreateRequest request, DeploymentConfigResponse config) {
        return switch (sourceType) {
            case UPLOAD -> releasePackageStorageService.readUploadedPackage(request.uploadToken(), config.applicationType());
            case BUILD_ARTIFACT -> resolveArtifactSnapshot(request.artifactId(), config);
            case HISTORY -> resolveHistorySnapshot(request.historyReleaseApplicationId(), config);
            case ONLINE_BUILD -> resolveOnlineBuildSnapshot(request, config);
        };
    }

    /** 复用打包产物:必须是当前应用与环境构建成功且制品可用的记录。 */
    private ReleasePackageSnapshot resolveArtifactSnapshot(Long artifactId, DeploymentConfigResponse config) {
        if (artifactId == null) throw new IllegalArgumentException("请选择可复用的打包产物");
        BuildArtifact artifact = buildArtifactMapper.selectById(artifactId);
        if (artifact == null) throw new IllegalArgumentException("打包产物不存在或已删除");
        if (!ARTIFACT_AVAILABLE.equals(artifact.getStatus())) {
            throw new IllegalArgumentException("打包产物不可用,请重新构建后再选择");
        }
        if (!config.applicationId().equals(artifact.getApplicationId())) {
            throw new IllegalArgumentException("打包产物不属于当前应用");
        }
        if (!config.applicationType().equals(artifact.getArtifactType())) {
            throw new IllegalArgumentException("打包产物类型与应用类型不匹配");
        }
        if (!releasePackageStorageService.exists(artifact.getStoragePath(), config.applicationType())) {
            throw new IllegalArgumentException("打包产物文件已不存在,请重新构建后再选择");
        }
        return new ReleasePackageSnapshot(artifact.getArtifactName(), artifact.getStoragePath(),
                artifact.getFileSize(), artifact.getSha256());
    }

    /** 复用历史包:必须是同一应用与环境且文件仍可用的历史发布包,复用后仍保存独立快照。 */
    private ReleasePackageSnapshot resolveHistorySnapshot(Long historyReleaseApplicationId, DeploymentConfigResponse config) {
        if (historyReleaseApplicationId == null) throw new IllegalArgumentException("请选择要复用的历史发布包");
        ReleaseApplication history = releaseApplicationMapper.selectById(historyReleaseApplicationId);
        if (history == null) throw new IllegalArgumentException("历史发布申请不存在或已删除");
        if (ReleaseStatus.WAITING.getValue().equals(history.getStatus())) {
            throw new IllegalArgumentException("只能复用已执行过的历史发布包");
        }
        if (!config.applicationId().equals(history.getApplicationId())
                || !config.environmentId().equals(history.getEnvironmentId())) {
            throw new IllegalArgumentException("只能复用同一应用与环境的历史发布包");
        }
        if (!releasePackageStorageService.exists(history.getPackagePath(), config.applicationType())) {
            throw new IllegalArgumentException("历史发布包文件已不可用,请选择其他发布包");
        }
        return new ReleasePackageSnapshot(history.getPackageName(), history.getPackagePath(),
                history.getPackageSize(), history.getPackageSha256());
    }

    /**
     * 在线打包来源:本期只校验并保存构建配置与分支快照,不创建构建任务、不绑定产物。
     */
    private ReleasePackageSnapshot resolveOnlineBuildSnapshot(ReleaseApplicationCreateRequest request,
            DeploymentConfigResponse config) {
        if (request.buildConfigId() == null) throw new IllegalArgumentException("请选择在线打包使用的构建配置");
        String branchName = trimToNull(request.branchName());
        if (branchName == null || !SAFE_BRANCH_NAME.matcher(branchName).matches()) {
            throw new IllegalArgumentException("在线打包分支名称不合法");
        }
        BuildConfigResponse buildConfig = getEnabledBuildConfig(request.buildConfigId());
        if (!config.applicationId().equals(buildConfig.applicationId())) {
            throw new IllegalArgumentException("构建配置与发布配置不属于同一应用");
        }
        if (buildConfig.environmentId() != null && !config.environmentId().equals(buildConfig.environmentId())) {
            throw new IllegalArgumentException("构建配置所属环境与发布配置不一致");
        }
        return new ReleasePackageSnapshot(null, null, 0L, null);
    }

    /** 生成并保存发布申请,版本号冲突时重新生成,最多重试固定次数。 */
    private ReleaseApplication insertApplication(ReleaseApplicationCreateRequest request, PackageSourceType sourceType,
            DeploymentConfigResponse config, Environment environment, ReleasePackageSnapshot packageSnapshot) {
        String versionPrefix = LocalDate.now().format(VERSION_DATE_FORMAT);
        for (int attempt = 1; attempt <= VERSION_RETRY_COUNT; attempt++) {
            String versionNo = nextVersionNo(versionPrefix);
            ReleaseApplication application = buildApplication(request, sourceType, config, environment,
                    packageSnapshot, versionNo);
            try {
                releaseApplicationMapper.insert(application);
                return application;
            } catch (DuplicateKeyException exception) {
                LOGGER.warn("发布版本号冲突,重新生成 versionNo={} attempt={}", versionNo, attempt);
            }
        }
        throw new IllegalStateException("发布版本号生成冲突,请稍后重试");
    }

    /** 按当天已使用最大序号生成下一个版本号。 */
    private String nextVersionNo(String versionPrefix) {
        Integer maxSequence = releaseApplicationMapper.selectMaxVersionSequence(versionPrefix);
        int sequence = maxSequence == null ? 1 : maxSequence + 1;
        return versionPrefix + ".V" + sequence;
    }

    /** 使用快照信息构建待执行发布申请,不写入任何凭证明文。 */
    private ReleaseApplication buildApplication(ReleaseApplicationCreateRequest request, PackageSourceType sourceType,
            DeploymentConfigResponse config, Environment environment, ReleasePackageSnapshot packageSnapshot,
            String versionNo) {
        ReleaseApplication application = new ReleaseApplication();
        application.setVersionNo(versionNo);
        // 常规发布默认任务类型;回滚记录的任务类型在 buildRollbackApplication 中设置
        application.setTaskType(ReleaseTaskType.DEPLOY.getCode());
        application.setApplicationId(config.applicationId());
        application.setApplicationName(config.applicationName());
        application.setApplicationType(config.applicationType());
        application.setEnvironmentId(config.environmentId());
        application.setEnvironmentName(environment.getEnvironmentName());
        application.setDeploymentConfigId(config.id());
        application.setDeploymentConfigSnapshotJson(writeSnapshot(toConfigSnapshot(config)));
        application.setPackageSourceType(sourceType.getCode());
        application.setArtifactId(PackageSourceType.BUILD_ARTIFACT == sourceType ? request.artifactId() : null);
        application.setBuildConfigId(PackageSourceType.ONLINE_BUILD == sourceType ? request.buildConfigId() : null);
        application.setBranchName(PackageSourceType.ONLINE_BUILD == sourceType ? trimToNull(request.branchName()) : null);
        application.setCommitId(resolveCommitId(request.commitId(), sourceType));
        application.setCommitMessage(PackageSourceType.ONLINE_BUILD == sourceType ? trimToNull(request.commitMessage()) : null);
        application.setCommitAuthor(PackageSourceType.ONLINE_BUILD == sourceType ? trimToNull(request.commitAuthor()) : null);
        application.setCommitTime(PackageSourceType.ONLINE_BUILD == sourceType ? parseCommitTime(request.commitTime()) : null);
        application.setPackageName(packageSnapshot.packageName());
        application.setPackagePath(packageSnapshot.packagePath());
        application.setPackageSize(packageSnapshot.packageSize() == null ? 0L : packageSnapshot.packageSize());
        application.setPackageSha256(packageSnapshot.packageSha256());
        application.setStatus(ReleaseStatus.WAITING.getValue());
        application.setContent(trimToNull(request.content()));
        application.setDescription(trimToNull(request.description()));
        application.setRollbackDescription(trimToNull(request.rollbackDescription()));
        return application;
    }

    /** 仅在线打包来源保存提交标识,且必须为十六进制摘要,避免前端传入任意文本。 */
    private String resolveCommitId(String commitId, PackageSourceType sourceType) {
        if (PackageSourceType.ONLINE_BUILD != sourceType) return null;
        String value = trimToNull(commitId);
        return value != null && SAFE_COMMIT_ID.matcher(value).matches() ? value : null;
    }

    /** 解析在线打包提交时间;无法识别时放弃保存时间,不阻断申请保存。 */
    private LocalDateTime parseCommitTime(String commitTime) {
        String value = trimToNull(commitTime);
        if (value == null) return null;
        try {
            return OffsetDateTime.parse(value).toLocalDateTime();
        } catch (DateTimeParseException exception) {
            try {
                return LocalDateTime.parse(value);
            } catch (DateTimeParseException ignored) {
                return null;
            }
        }
    }

    /** 保存申请目标主机快照,按前端选择顺序记录调度次序。 */
    private void insertApplicationHosts(Long releaseApplicationId, List<Host> hosts) {
        for (int index = 0; index < hosts.size(); index++) {
            Host host = hosts.get(index);
            ReleaseApplicationHost snapshot = new ReleaseApplicationHost();
            snapshot.setReleaseApplicationId(releaseApplicationId);
            snapshot.setHostId(host.getId());
            snapshot.setHostName(host.getHostName());
            snapshot.setHostAddress(host.getHostAddress());
            snapshot.setSshPort(host.getSshPort());
            snapshot.setHostSnapshotJson(writeSnapshot(new ReleaseHostConnectionSnapshot(host.getHostName(),
                    host.getHostAddress(), host.getSshPort(), host.getLoginUser(), host.getLoginType())));
            snapshot.setSortOrder(index);
            releaseApplicationHostMapper.insert(snapshot);
        }
    }

    /** 将发布配置响应转换为脱敏快照,不包含任何凭证字段。 */
    private ReleaseConfigSnapshot toConfigSnapshot(DeploymentConfigResponse config) {
        List<ReleaseConfigVariableSnapshot> variables = config.variables() == null ? List.of()
                : config.variables().stream()
                        .map(variable -> new ReleaseConfigVariableSnapshot(variable.variableKey(), variable.valueType(),
                                variable.plainValue(), variable.sortOrder()))
                        .toList();
        return new ReleaseConfigSnapshot(config.id(), config.configName(), config.applicationId(),
                config.applicationName(), config.applicationType(), config.environmentId(), config.environmentName(),
                config.hostGroupId(), config.hostGroupName(), config.databaseConfigId(), config.databaseConfigName(),
                config.deploymentMode(), config.maxParallelism(),
                config.backupEnabled() == null || config.backupEnabled() != 0, variables,
                config.scriptMode() == null ? 0 : config.scriptMode(), config.startScriptContent(),
                config.stopScriptContent());
    }

    /** 批量加载发布申请的主机快照,避免逐条查询。 */
    private Map<Long, List<ReleaseHostSnapshotResponse>> loadHostSnapshots(List<Long> releaseApplicationIds) {
        if (releaseApplicationIds.isEmpty()) return Map.of();
        return releaseApplicationHostMapper.selectList(Wrappers.<ReleaseApplicationHost>lambdaQuery()
                        .in(ReleaseApplicationHost::getReleaseApplicationId, releaseApplicationIds)
                        .orderByAsc(ReleaseApplicationHost::getSortOrder))
                .stream()
                .collect(Collectors.groupingBy(ReleaseApplicationHost::getReleaseApplicationId,
                        Collectors.mapping(host -> new ReleaseHostSnapshotResponse(host.getHostId(), host.getHostName(),
                                host.getHostAddress(), host.getSshPort()), Collectors.toList())));
    }

    /** 将发布申请实体转换为列表响应,配置名称取自配置快照。 */
    private ReleaseApplicationResponse toResponse(ReleaseApplication application, List<ReleaseHostSnapshotResponse> hosts,
            String operatorName) {
        ReleaseConfigSnapshot configSnapshot = readConfigSnapshot(application.getDeploymentConfigSnapshotJson());
        return new ReleaseApplicationResponse(application.getId(), application.getVersionNo(),
                application.getTaskType(), application.getRollbackFromId(), application.getRollbackFromVersion(),
                application.getApplicationId(), application.getApplicationName(), application.getApplicationType(),
                application.getEnvironmentId(), application.getEnvironmentName(), application.getDeploymentConfigId(),
                configSnapshot == null ? null : configSnapshot.configName(),
                configSnapshot == null ? null : configSnapshot.databaseConfigId(),
                configSnapshot == null ? null : configSnapshot.databaseConfigName(),
                hosts.size(), hosts, application.getPackageSourceType(),
                PackageSourceType.labelOf(application.getPackageSourceType()), application.getPackageName(),
                application.getPackageSize(), application.getPackageSha256(), application.getArtifactId(),
                application.getBuildConfigId(), application.getBranchName(), application.getCommitId(),
                application.getCommitMessage(), application.getCommitAuthor(), application.getCommitTime(),
                application.getStatus(), ReleaseStatus.labelOf(application.getStatus()),
                application.getContent(), application.getDescription(), application.getRollbackDescription(),
                application.getExecutionNo(), hasExecutionLog(application), application.getDurationSeconds(),
                operatorName, application.getCreateTime());
    }

    /** 判断是否已生成可查看的执行日志。 */
    private Boolean hasExecutionLog(ReleaseApplication application) {
        return application.getExecutionNo() != null && !application.getExecutionNo().isBlank();
    }

    /** 解析发布配置快照,历史快照格式异常时不影响列表展示。 */
    private ReleaseConfigSnapshot readConfigSnapshot(String snapshotJson) {
        if (snapshotJson == null || snapshotJson.isBlank()) return null;
        try {
            return objectMapper.readValue(snapshotJson, ReleaseConfigSnapshot.class);
        } catch (JsonProcessingException exception) {
            LOGGER.warn("解析发布配置快照失败 message={}", exception.getMessage());
            return null;
        }
    }

    /** 序列化快照;失败属于不可恢复的服务端问题,直接中断保存避免写入半成品数据。 */
    private String writeSnapshot(Object snapshot) {
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException exception) {
            LOGGER.error("生成发布申请快照失败", exception);
            throw new IllegalStateException("发布申请快照生成失败,请稍后重试", exception);
        }
    }

    /** 去除首尾空白,空白字符串统一转为 null,避免写入无意义内容。 */
    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
