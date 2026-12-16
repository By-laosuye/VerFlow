package com.laosuye.verflow.modules.release.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.release.dto.BranchInspectResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseAiDiagnosisResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseExecutionResponse;
import com.laosuye.verflow.modules.build.dto.BuildTaskLogResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseApplicationCreateRequest;
import com.laosuye.verflow.modules.release.dto.ReleaseApplicationBatchDeleteRequest;
import com.laosuye.verflow.modules.release.dto.ReleaseApplicationBatchDeleteResult;
import com.laosuye.verflow.modules.release.dto.ReleaseApplicationResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseCurrentVersionResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseApplicationUpdateRequest;
import com.laosuye.verflow.modules.release.dto.ReleaseArtifactOptionResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseConfigDriftResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseConfigOptionResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseHistoryPackageResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseHostSnapshotResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseLogContentResponse;
import com.laosuye.verflow.modules.release.dto.ReleaseNoteDraftRequest;
import com.laosuye.verflow.modules.release.dto.ReleaseNoteDraftResponse;
import com.laosuye.verflow.modules.release.dto.ReleasePackageUploadResponse;
import com.laosuye.verflow.modules.release.service.ReleaseAiDiagnosisService;
import com.laosuye.verflow.modules.release.service.ReleaseApplicationService;
import com.laosuye.verflow.modules.release.service.ReleaseExecutionService;
import com.laosuye.verflow.modules.release.service.ReleaseExecutionStreamService;
import com.laosuye.verflow.modules.release.service.ReleaseNoteDraftService;
import com.laosuye.verflow.modules.release.service.ReleasePackageStorageService;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.nio.file.Files;
import java.util.List;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 发布申请接口,提供列表、新建、选项查询、发布包上传、执行发起、回滚、执行进度、日志与取消。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/release-applications")
public class ReleaseApplicationController {

    /** 发布申请业务服务。 */
    @Autowired
    private ReleaseApplicationService releaseApplicationService;
    /** 发布包受控存储服务。 */
    @Autowired
    private ReleasePackageStorageService releasePackageStorageService;
    /** 发布执行服务。 */
    @Autowired
    private ReleaseExecutionService releaseExecutionService;
    /** 发布执行实时推送服务。 */
    @Autowired
    private ReleaseExecutionStreamService releaseExecutionStreamService;
    /** 发布说明草稿编排服务。 */
    @Autowired
    private ReleaseNoteDraftService releaseNoteDraftService;
    /** 发布失败智能诊断服务。 */
    @Autowired
    private ReleaseAiDiagnosisService releaseAiDiagnosisService;

    /**
     * 根据上次成功发布到当前分支的提交范围生成发布说明草稿。
     * 只读接口，不写库，也不创建构建或发布任务。
     */
    @PostMapping("/release-note-draft")
    public ApiResponse<ReleaseNoteDraftResponse> releaseNoteDraft(
            @Valid @RequestBody ReleaseNoteDraftRequest request) {
        return ApiResponse.success(releaseNoteDraftService.generate(request));
    }

    /** 按应用、环境和状态分页查询发布申请。 */
    @GetMapping
    public ApiResponse<PageResponse<ReleaseApplicationResponse>> page(
            @RequestParam(required = false) Long applicationId,
            @RequestParam(required = false) Long environmentId,
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(releaseApplicationService.page(applicationId, environmentId, status, pageNo, pageSize));
    }

    /** 保存一条待执行发布申请,不启动构建也不执行发布。 */
    @PostMapping
    @OperationLog(module = "发布管理", type = OperationType.CREATE, desc = "新建发布申请",
            targetType = "ReleaseApplication", targetId = "#result.id", targetName = "#result.versionNo")
    public ApiResponse<ReleaseApplicationResponse> create(@Valid @RequestBody ReleaseApplicationCreateRequest request) {
        return ApiResponse.success(releaseApplicationService.create(request));
    }

    /** 查询单条发布申请,供编辑页回显原申请快照。 */
    @GetMapping("/{id}")
    public ApiResponse<ReleaseApplicationResponse> detail(@PathVariable Long id) {
        return ApiResponse.success(releaseApplicationService.get(id));
    }

    /** 查询申请快照与当前发布配置的差异,供执行前确认弹窗提示配置已变更;只读,不阻断发布。 */
    @GetMapping("/{id}/config-drift")
    public ApiResponse<ReleaseConfigDriftResponse> configDrift(@PathVariable Long id) {
        return ApiResponse.success(releaseApplicationService.configDrift(id));
    }

    /** 修改待执行发布申请的范围、说明与发布包；已执行或已终态的记录不可修改。 */
    @PutMapping("/{id}")
    @OperationLog(module = "发布管理", type = OperationType.UPDATE, desc = "修改发布申请",
            targetType = "ReleaseApplication", targetId = "#id")
    public ApiResponse<ReleaseApplicationResponse> update(@PathVariable Long id,
            @Valid @RequestBody ReleaseApplicationUpdateRequest request) {
        return ApiResponse.success(releaseApplicationService.update(id, request));
    }

    /** 发起待执行发布申请的异步执行。 */
    @PostMapping("/{id}/execute")
    @OperationLog(module = "发布管理", type = OperationType.EXECUTE, desc = "发起发布执行",
            targetType = "ReleaseApplication", targetId = "#id")
    public ApiResponse<ReleaseExecutionResponse> execute(@PathVariable Long id) {
        return ApiResponse.success(releaseExecutionService.execute(id));
    }

    /**
     * 回滚到指定发布记录:重新部署该版本使用的发布包。
     * 生成一条新的待执行记录并返回,由前端随后调用执行接口启动,便于复用执行页与实时日志。
     */
    @PostMapping("/{id}/rollback")
    @OperationLog(module = "发布管理", type = OperationType.ROLLBACK, desc = "回滚到指定发布版本",
            targetType = "ReleaseApplication", targetId = "#id")
    public ApiResponse<ReleaseApplicationResponse> rollback(@PathVariable Long id) {
        return ApiResponse.success(releaseApplicationService.rollback(id));
    }

    /**
     * 重试失败或超时的发布记录:按原快照生成一条新的待执行记录并返回,
     * 由前端随后调用执行接口启动,复用执行页与实时日志。
     */
    @PostMapping("/{id}/retry")
    @OperationLog(module = "发布管理", type = OperationType.EXECUTE, desc = "重试发布",
            targetType = "ReleaseApplication", targetId = "#id")
    public ApiResponse<ReleaseApplicationResponse> retry(@PathVariable Long id) {
        return ApiResponse.success(releaseApplicationService.retry(id));
    }

    /** 查询发布执行进度、步骤与主机状态。 */
    @GetMapping("/{id}/execution")
    public ApiResponse<ReleaseExecutionResponse> execution(@PathVariable Long id) {
        return ApiResponse.success(releaseExecutionService.get(id));
    }

    /** 按偏移量读取发布执行增量日志。 */
    @GetMapping("/{id}/execution/logs")
    public ApiResponse<BuildTaskLogResponse> executionLogs(@PathVariable Long id,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "日志偏移量不能小于0") long offset) throws IOException {
        return ApiResponse.success(releaseExecutionService.readLog(id, offset));
    }

    /** 读取发布执行日志全文,用于成功或失败后回看日志详情。 */
    @GetMapping("/{id}/execution/log")
    public ApiResponse<ReleaseLogContentResponse> executionLogFull(@PathVariable Long id) throws IOException {
        return ApiResponse.success(releaseExecutionService.readFullLog(id));
    }

    /**
     * 下载执行日志文件。
     * type=release 下载发布执行日志,type=build 下载在线打包原始日志。
     * 下载内容与页面一致,已剥离终端颜色码等控制序列。
     */
    @GetMapping("/{id}/execution/log/download")
    public ResponseEntity<Resource> downloadExecutionLog(@PathVariable Long id,
            @RequestParam(defaultValue = "release") String type) throws IOException {
        ReleaseExecutionService.LogDownload download = releaseExecutionService.resolveDownload(id, type);
        byte[] content = releaseExecutionService.readDownloadContent(download);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + download.fileName() + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(content.length)
                .body(new ByteArrayResource(content));
    }

    /** 下载本次发布实际使用的发布包,执行页可按主机逐台下载留档。 */
    @GetMapping("/{id}/package/download")
    public ResponseEntity<Resource> downloadPackage(@PathVariable Long id) throws IOException {
        ReleaseApplicationService.PackageDownload download = releaseApplicationService.resolvePackageDownload(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + download.fileName() + "\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(Files.size(download.file()))
                .body(new FileSystemResource(download.file()));
    }

    /** 删除发布记录,同时清理执行日志、上传包与在线打包任务及其制品。 */
    @DeleteMapping("/{id}")
    @OperationLog(module = "发布管理", type = OperationType.DELETE, desc = "删除发布记录",
            targetType = "ReleaseApplication", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        releaseApplicationService.delete(id);
        return ApiResponse.success(null);
    }

    /**
     * 批量删除发布记录。
     * 逐条复用单条删除逻辑,单条失败不影响其余记录,结果按记录逐条返回。
     * 使用 POST 而非带请求体的 DELETE,与其余批量接口保持一致,避免部分代理丢弃 DELETE 请求体。
     */
    @PostMapping("/batch-delete")
    @OperationLog(module = "发布管理", type = OperationType.DELETE, desc = "批量删除发布记录",
            targetType = "ReleaseApplication")
    public ApiResponse<ReleaseApplicationBatchDeleteResult> batchDelete(
            @Valid @RequestBody ReleaseApplicationBatchDeleteRequest request) {
        return ApiResponse.success(releaseApplicationService.deleteBatch(request.ids()));
    }

    /**
     * 实时推送发布执行进度与日志增量。
     * 事件类型：progress 进度快照、log 日志增量、done 执行与日志均结束；
     * 前端断线后可按最后偏移量重新连接，或回退到/execution 与 /execution/logs 轮询。
     */
    @GetMapping(value = "/{id}/execution/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter executionStream(@PathVariable Long id,
            @RequestParam(defaultValue = "0") @Min(value = 0, message = "日志偏移量不能小于0") long offset,
            HttpServletResponse response) {
        // 关闭反向代理缓冲，保证事件按写入顺序即时到达浏览器
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Accel-Buffering", "no");
        return releaseExecutionStreamService.stream(id, offset);
    }

    /** 请求取消待排队或执行中的发布。 */
    @PostMapping("/{id}/cancel")
    @OperationLog(module = "发布管理", type = OperationType.CANCEL, desc = "取消发布",
            targetType = "ReleaseApplication", targetId = "#id")
    public ApiResponse<Void> cancel(@PathVariable Long id) {
        releaseExecutionService.cancel(id);
        return ApiResponse.success(null);
    }

    /** 对失败或超时的发布执行生成智能诊断，只读接口，不写库、不改发布状态。 */
    @PostMapping("/{id}/ai-diagnosis")
    public ApiResponse<ReleaseAiDiagnosisResponse> aiDiagnosis(@PathVariable Long id) {
        return ApiResponse.success(releaseAiDiagnosisService.diagnose(id));
    }

    /**
     * 查询指定应用与环境最近一次成功发布的版本，供发布确认弹窗展示当前线上版本。
     * 只读接口，查询不到记录时返回空对象，由页面展示占位文案，不影响发布流程。
     */
    @GetMapping("/options/current-version")
    public ApiResponse<ReleaseCurrentVersionResponse> currentVersion(@RequestParam Long applicationId,
            @RequestParam Long environmentId) {
        return ApiResponse.success(releaseApplicationService.getCurrentOnlineVersion(applicationId, environmentId));
    }

    /** 查询新建申请可选的发布配置级联数据。 */
    @GetMapping("/options/configurations")
    public ApiResponse<List<ReleaseConfigOptionResponse>> configOptions() {
        return ApiResponse.success(releaseApplicationService.listConfigOptions());
    }

    /** 查询指定发布配置已关联的启用主机,作为新建申请的默认发布范围。 */
    @GetMapping("/options/configurations/{deploymentConfigId}/hosts")
    public ApiResponse<List<ReleaseHostSnapshotResponse>> configHosts(@PathVariable Long deploymentConfigId) {
        return ApiResponse.success(releaseApplicationService.listConfigHosts(deploymentConfigId));
    }

    /** 查询当前应用与环境可复用的打包产物。 */
    @GetMapping("/options/artifacts")
    public ApiResponse<List<ReleaseArtifactOptionResponse>> artifactOptions(@RequestParam Long applicationId,
            @RequestParam Long environmentId) {
        return ApiResponse.success(releaseApplicationService.listArtifactOptions(applicationId, environmentId));
    }

    /** 查询当前应用与环境可复用的历史发布包。 */
    @GetMapping("/options/history-packages")
    public ApiResponse<List<ReleaseHistoryPackageResponse>> historyPackages(@RequestParam Long applicationId,
            @RequestParam Long environmentId) {
        return ApiResponse.success(releaseApplicationService.listHistoryPackages(applicationId, environmentId));
    }

    /** 上传发布包到受控目录,返回保存申请时需要回传的受控上传令牌。 */
    @PostMapping("/upload")
    @OperationLog(module = "发布管理", type = OperationType.UPLOAD, desc = "上传发布包",
            targetType = "ReleasePackage", targetName = "#file.originalFilename")
    public ApiResponse<ReleasePackageUploadResponse> upload(@RequestParam("file") MultipartFile file,
            @RequestParam("applicationType") String applicationType) {
        return ApiResponse.success(releasePackageStorageService.store(file, applicationType));
    }

    /** 查询指定构建配置对应的远程分支,供在线打包来源选择。 */
    @GetMapping("/options/build-configs/{buildConfigId}/branches")
    public ApiResponse<List<String>> branches(@PathVariable Long buildConfigId) {
        return ApiResponse.success(releaseApplicationService.listBuildConfigBranches(buildConfigId));
    }

    /** 查询构建配置指定分支的最新一次提交,仅用于确认在线打包的发布内容。 */
    @GetMapping("/options/build-configs/{buildConfigId}/branch-inspect")
    public ApiResponse<BranchInspectResponse> branchInspect(@PathVariable Long buildConfigId,
            @RequestParam String branchName) {
        return ApiResponse.success(releaseApplicationService.getBuildConfigBranchContext(buildConfigId, branchName));
    }
}
