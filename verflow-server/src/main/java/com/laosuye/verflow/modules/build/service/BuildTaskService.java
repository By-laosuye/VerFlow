package com.laosuye.verflow.modules.build.service;

import com.baomidou.mybatisplus.core.metadata.IPage;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.modules.application.entity.Application;
import com.laosuye.verflow.modules.application.service.ApplicationService;
import com.laosuye.verflow.modules.build.dto.BuildArtifactResponse;
import com.laosuye.verflow.modules.build.dto.BuildStepSnapshot;
import com.laosuye.verflow.modules.build.dto.BuildTaskCreateRequest;
import com.laosuye.verflow.modules.build.dto.BuildTaskLogResponse;
import com.laosuye.verflow.modules.build.dto.BuildTaskResponse;
import com.laosuye.verflow.modules.build.dto.BuildTaskSnapshot;
import com.laosuye.verflow.modules.build.entity.BuildTask;
import com.laosuye.verflow.modules.build.mapper.BuildTaskMapper;
import com.laosuye.verflow.modules.delivery.dto.BuildConfigResponse;
import com.laosuye.verflow.modules.delivery.service.BuildConfigService;
import com.laosuye.verflow.modules.environment.entity.Environment;
import com.laosuye.verflow.modules.environment.service.EnvironmentService;
import com.laosuye.verflow.modules.message.enums.MessageBusinessType;
import com.laosuye.verflow.modules.message.service.MessageCleanupService;
import com.laosuye.verflow.modules.system.service.GlobalConfigService;
import com.laosuye.verflow.modules.system.service.SysUserService;
import jakarta.annotation.Resource;
import java.io.IOException;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 打包任务服务，负责创建快照、状态流转、查询、取消和受控删除。 @author laosuye */
@Service
public class BuildTaskService {
    private static final List<String> TERMINAL_STATUSES = List.of("成功", "失败", "已取消", "超时");
    @Resource private BuildTaskMapper buildTaskMapper;
    @Resource private ObjectMapper objectMapper;
    @Autowired private BuildConfigService buildConfigService;
    @Autowired private ApplicationService applicationService;
    @Autowired private EnvironmentService environmentService;
    @Autowired private BuildWorkspaceService buildWorkspaceService;
    @Autowired private BuildLogService buildLogService;
    @Autowired private BuildArtifactService buildArtifactService;
    @Autowired private BuildConcurrencyService buildConcurrencyService;
    @Autowired private BuildExecutionService buildExecutionService;
    @Autowired private SysUserService sysUserService;
    /** 全局配置服务，创建任务时解析本次构建实际使用的 JDK。 */
    @Autowired private GlobalConfigService globalConfigService;
    /** 消息清理服务，删除任务时同步清掉该任务的打包消息。 */
    @Autowired private MessageCleanupService messageCleanupService;

    /** 创建独立任务及不可变快照，并在事务提交后加入异步队列。 */
    @Transactional(rollbackFor = Exception.class)
    public BuildTaskResponse create(BuildTaskCreateRequest request) {
        return createInternal(request, true, null);
    }

    /**
     * 创建由发布执行线程内联执行的打包任务：只落库与快照，不投递异步队列。
     * 发布流程在自身线程内运行构建，避免“发布等待构建”与“构建等待空闲线程”互相阻塞，
     * 同时保证 Git 拉取、打包输出能够实时同步到发布执行日志。
     *
     * @param request 构建任务创建请求
     * @return 新建任务快照
     */
    @Transactional(rollbackFor = Exception.class)
    public BuildTaskResponse createForInlineBuild(BuildTaskCreateRequest request) {
        return createInternal(request, false, null);
    }

    /**
     * 创建内联执行的打包任务，任务号取自发布版本号。
     * 任务号同时用于本地构建工作目录、制品归档目录与界面展示，
     * 按版本号命名后可直接从目录名看出这次打包属于哪个发布版本。
     *
     * @param request 构建任务创建请求
     * @param versionNo 发布申请版本号，为空时回退为平台默认任务号
     * @return 新建任务快照
     */
    @Transactional(rollbackFor = Exception.class)
    public BuildTaskResponse createForInlineBuild(BuildTaskCreateRequest request, String versionNo) {
        return createInternal(request, false, versionNo);
    }

    /** 统一的构建任务落库逻辑，异步投递与任务号来源由调用方决定。 */
    private BuildTaskResponse createInternal(BuildTaskCreateRequest request, boolean submitAsync, String versionNo) {
        buildWorkspaceService.getWorkspaceRoot();
        BuildConfigResponse config = buildConfigService.get(request.buildConfigId());
        if (!Integer.valueOf(1).equals(config.status())) throw new IllegalArgumentException("构建配置已停用，不能发起打包");
        Application application = applicationService.getRequiredApplication(config.applicationId()); Environment environment = environmentService.getRequiredEnvironment(config.environmentId());
        if (!Integer.valueOf(1).equals(environment.getStatus())) throw new IllegalArgumentException("关联环境已停用，不能发起打包");
        if (hasActiveTask(application.getId())) throw new IllegalStateException("该应用已有执行中的打包任务，请等待完成或取消后重试");
        String branch = request.branchName() == null || request.branchName().isBlank() ? config.defaultBranch() : request.branchName().trim();
        BuildTask task = new BuildTask(); task.setTaskNo(versionNo == null || versionNo.isBlank() ? createTaskNo() : createVersionTaskNo(versionNo)); task.setBuildConfigId(config.id()); task.setApplicationId(application.getId()); task.setEnvironmentId(environment.getId());
        task.setApplicationName(application.getApplicationName()); task.setEnvironmentName(environment.getEnvironmentName()); task.setRepositoryUrl(config.repositoryUrl()); task.setGitCredentialId(config.gitCredentialId()); task.setBranchName(branch); task.setStatus("待排队");
        task.setConfigSnapshotJson(writeSnapshot(config, application, environment)); buildTaskMapper.insert(task);
        if (submitAsync) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() { @Override public void afterCommit() { buildExecutionService.submit(task.getId()); } });
        }
        return toResponse(task, sysUserService.resolveName(task.getCreateUserId()));
    }
    /** 分页查询打包任务，仅允许按已建索引字段筛选。 */
    public PageResponse<BuildTaskResponse> page(Long applicationId, Long environmentId, String status, long pageNo, long pageSize) {
        Page<BuildTask> page = new Page<>(pageNo, pageSize); IPage<BuildTask> result = buildTaskMapper.selectPage(page, Wrappers.<BuildTask>lambdaQuery()
                .eq(applicationId != null, BuildTask::getApplicationId, applicationId).eq(environmentId != null, BuildTask::getEnvironmentId, environmentId)
                .eq(status != null && !status.isBlank(), BuildTask::getStatus, status).orderByDesc(BuildTask::getCreateTime));
        java.util.Map<Long, String> operatorNames = sysUserService.resolveNames(result.getRecords().stream().map(BuildTask::getCreateUserId).toList());
        return new PageResponse<>(result.getRecords().stream()
                .map(task -> toResponse(task, operatorNames.getOrDefault(task.getCreateUserId(), "系统")))
                .toList(), result.getTotal(), result.getCurrent(), result.getSize());
    }
    /** 获取任务详情。 */
    public BuildTaskResponse get(Long id) { BuildTask task = getRequiredTask(id); return toResponse(task, sysUserService.resolveName(task.getCreateUserId())); }
    /** 请求取消排队或执行中的任务。 */
    public void cancel(Long id) {
        BuildTask task = getRequiredTask(id); if (TERMINAL_STATUSES.contains(task.getStatus())) throw new IllegalStateException("终态任务不能取消");
        buildConcurrencyService.requestCancel(task.getTaskNo());
        if ("待排队".equals(task.getStatus())) { task.setStatus("已取消"); task.setEndTime(LocalDateTime.now()); buildTaskMapper.updateById(task); }
    }
    /** 按安全偏移量读取任务日志。 */
    public BuildTaskLogResponse readLog(Long id, long offset) throws IOException {
        BuildTask task = getRequiredTask(id); if (task.getLogFilePath() == null) return new BuildTaskLogResponse(offset, offset, TERMINAL_STATUSES.contains(task.getStatus()), "");
        Path path = buildWorkspaceService.resolveWithin(buildWorkspaceService.getWorkspaceRoot(), task.getLogFilePath()); return buildLogService.read(path, offset, TERMINAL_STATUSES.contains(task.getStatus()));
    }
    /** 删除终态任务的制品、日志和平台专属目录；文件删除失败时保留数据库任务记录。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) throws IOException {
        BuildTask task = getRequiredTask(id); if (!TERMINAL_STATUSES.contains(task.getStatus())) throw new IllegalStateException("仅终态任务允许删除");
        try {
            buildWorkspaceService.deleteTaskWorkspace(task.getTaskNo());
        } catch (IOException exception) {
            throw new IllegalArgumentException("删除失败：任务临时目录被占用，请稍后重试或关闭占用该目录的程序", exception);
        }
        buildArtifactService.deleteByTaskId(id);
        buildWorkspaceService.deleteTaskArtifactDirectory(task.getTaskNo());
        // 打包消息按任务号记录,任务删除后消息会指向不存在的记录,需要一并清理
        messageCleanupService.deleteByBusiness(MessageBusinessType.BUILD_TASK, null, task.getTaskNo());
        buildTaskMapper.deleteById(id);
    }
    private boolean hasActiveTask(Long applicationId) { Long count = buildTaskMapper.selectCount(Wrappers.<BuildTask>lambdaQuery().eq(BuildTask::getApplicationId, applicationId).in(BuildTask::getStatus, "待排队", "执行中")); return count != null && count > 0; }
    private BuildTask getRequiredTask(Long id) { BuildTask task = buildTaskMapper.selectById(id); if (task == null) throw new IllegalArgumentException("打包任务不存在或已删除"); return task; }
    private String writeSnapshot(BuildConfigResponse config, Application application, Environment environment) {
        // 快照固化生效 JDK：构建配置优先，留空回落全局配置，二者都为空则继承服务进程 JAVA_HOME
        String jdkHome = globalConfigService.resolveEffectiveJavaHome(config.jdkHome());
        BuildTaskSnapshot snapshot = new BuildTaskSnapshot(config.configName(), config.buildTool(), jdkHome, config.artifactSourcePath(), config.artifactPackagingMode(), config.artifactNameRule(), config.timeoutSeconds(), application.getApplicationCode(), application.getApplicationType(), environment.getEnvironmentCode(),
                config.steps().stream().map(step -> new BuildStepSnapshot(step.stepOrder(), step.stepName(), step.operationType(), List.copyOf(step.arguments()), step.workingDirectory(), step.timeoutSeconds())).toList());
        try { return objectMapper.writeValueAsString(snapshot); } catch (JsonProcessingException exception) { throw new IllegalStateException("构建任务快照序列化失败", exception); }
    }
    private String createTaskNo() { return "BLD" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + UUID.randomUUID().toString().replace("-", "").substring(0, 8).toUpperCase(); }

    /**
     * 由发布版本号生成任务号，例如 20261130.V8 → BLD-20261130-V8。
     * 任务号会作为本地工作目录名，因此只保留字母数字与连字符；同名任务已存在时追加序号，
     * 保证同一版本重复打包也不会冲突。
     */
    private String createVersionTaskNo(String versionNo) {
        String sanitized = versionNo.replaceAll("[^A-Za-z0-9]+", "-").replaceAll("(^-+)|(-+$)", "");
        if (sanitized.isEmpty()) return createTaskNo();
        String base = "BLD-" + sanitized;
        if (base.length() > 56) base = base.substring(0, 56).replaceAll("-+$", "");
        String candidate = base;
        for (int attempt = 2; attempt <= 50; attempt++) {
            Long count = buildTaskMapper.selectCount(Wrappers.<BuildTask>lambdaQuery().eq(BuildTask::getTaskNo, candidate));
            if (count == null || count == 0) return candidate;
            candidate = base + "-" + attempt;
        }
        throw new IllegalStateException("打包任务号生成冲突，请稍后重试");
    }
    private BuildTaskResponse toResponse(BuildTask task, String operatorName) {
        String configName = ""; try { configName = objectMapper.readValue(task.getConfigSnapshotJson(), BuildTaskSnapshot.class).configName(); } catch (JsonProcessingException ignored) { configName = "历史构建配置"; }
        List<BuildArtifactResponse> artifacts = buildArtifactService.listResponses(task.getId()); return new BuildTaskResponse(task.getId(), task.getTaskNo(), task.getBuildConfigId(), configName, task.getApplicationId(), task.getApplicationName(), task.getEnvironmentId(), task.getEnvironmentName(), task.getBranchName(), task.getCommitId(), task.getCommitMessage(), task.getStatus(), task.getFailureReason(), task.getCreateTime(), task.getStartTime(), task.getEndTime(), task.getDurationSeconds(), artifacts, operatorName);
    }
}
