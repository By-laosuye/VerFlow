package com.laosuye.verflow.modules.database.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.database.dto.DbScriptBatchMarkRequest;
import com.laosuye.verflow.modules.database.dto.DbScriptBatchResetRequest;
import com.laosuye.verflow.modules.database.dto.DbScriptBatchResult;
import com.laosuye.verflow.modules.database.dto.DbScriptBatchStatusResult;
import com.laosuye.verflow.modules.database.dto.DbScriptExecutionResponse;
import com.laosuye.verflow.modules.database.dto.DbScriptExecutionPlanResponse;
import com.laosuye.verflow.modules.database.dto.DbScriptLogResponse;
import com.laosuye.verflow.modules.database.dto.DbScriptRequest;
import com.laosuye.verflow.modules.database.dto.DbScriptResetRequest;
import com.laosuye.verflow.modules.database.dto.DbScriptResponse;
import com.laosuye.verflow.modules.database.entity.DbScript;
import com.laosuye.verflow.modules.database.service.DbScriptExecutionService;
import com.laosuye.verflow.modules.database.service.DbScriptExecutionPlanService;
import com.laosuye.verflow.modules.database.service.DbScriptExportService;
import com.laosuye.verflow.modules.database.service.DbScriptService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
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

/**
 * 数据库脚本及执行记录接口。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api")
public class DbScriptController {

    /** 脚本管理服务。 */
    @Autowired
    private DbScriptService dbScriptService;
    /** 脚本执行服务。 */
    @Autowired
    private DbScriptExecutionService dbScriptExecutionService;
    /** 脚本执行计划服务，提供只读预览。 */
    @Autowired
    private DbScriptExecutionPlanService dbScriptExecutionPlanService;
    /** 脚本导出服务。 */
    @Autowired
    private DbScriptExportService dbScriptExportService;

    /** 分页查询脚本。 */
    @GetMapping("/db-scripts")
    public ApiResponse<PageResponse<DbScriptResponse>> page(
            @RequestParam(required = false) Long databaseConfigId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(dbScriptService.page(databaseConfigId, status, keyword, pageNo, pageSize));
    }

    /** 新增脚本。 */
    @PostMapping("/db-scripts")
    @OperationLog(module = "数据库管理", type = OperationType.CREATE, desc = "新增数据库脚本",
            targetType = "DbScript", targetId = "#result.id", targetName = "#result.scriptDate",
            includeRequest = false)
    public ApiResponse<DbScriptResponse> create(@Valid @RequestBody DbScriptRequest request) {
        return ApiResponse.success(dbScriptService.create(request));
    }

    /** 修改脚本。 */
    @PutMapping("/db-scripts/{id}")
    @OperationLog(module = "数据库管理", type = OperationType.UPDATE, desc = "修改数据库脚本",
            targetType = "DbScript", targetId = "#id", includeRequest = false)
    public ApiResponse<DbScriptResponse> update(@PathVariable Long id, @Valid @RequestBody DbScriptRequest request) {
        return ApiResponse.success(dbScriptService.update(id, request));
    }

    /** 逻辑删除脚本。 */
    @DeleteMapping("/db-scripts/{id}")
    @OperationLog(module = "数据库管理", type = OperationType.DELETE, desc = "删除数据库脚本",
            targetType = "DbScript", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        dbScriptService.delete(id);
        return ApiResponse.success(null);
    }

    /** 批量标记脚本为已同步。 */
    @PostMapping("/db-scripts/batch-mark-synced")
    @OperationLog(module = "数据库管理", type = OperationType.SYNC, desc = "批量标记脚本已同步",
            targetType = "DbScript", targetId = "#request.ids")
    public ApiResponse<DbScriptBatchStatusResult> markSyncedBatch(
            @Valid @RequestBody DbScriptBatchMarkRequest request) {
        return ApiResponse.success(dbScriptService.markSyncedBatch(request.ids()));
    }

    /** 批量重置脚本为未同步。 */
    @PostMapping("/db-scripts/batch-reset")
    @OperationLog(module = "数据库管理", type = OperationType.RESET, desc = "批量重置脚本为未同步",
            targetType = "DbScript", targetId = "#request.ids")
    public ApiResponse<DbScriptBatchStatusResult> resetBatch(
            @Valid @RequestBody DbScriptBatchResetRequest request) {
        return ApiResponse.success(dbScriptService.resetBatch(request.ids(), request.reason()));
    }

    /** 人工标记脚本为已同步。 */
    @PostMapping("/db-scripts/{id}/mark-synced")
    @OperationLog(module = "数据库管理", type = OperationType.SYNC, desc = "标记脚本已同步",
            targetType = "DbScript", targetId = "#id")
    public ApiResponse<DbScriptResponse> markSynced(@PathVariable Long id) {
        return ApiResponse.success(dbScriptService.markSynced(id));
    }

    /**
     * 查询单条脚本的执行计划。
     * 只读解析脚本文本，不连接目标库、不执行 SQL，也不返回任何凭据信息。
     */
    @GetMapping("/db-scripts/{id}/execution-plan")
    public ApiResponse<DbScriptExecutionPlanResponse> executionPlan(@PathVariable Long id) {
        return ApiResponse.success(dbScriptExecutionPlanService.build(id));
    }

    /** 手动执行脚本，生产环境需要 confirm=true。 */
    @PostMapping("/db-scripts/{id}/execute")
    @OperationLog(module = "数据库管理", type = OperationType.EXECUTE, desc = "手动执行数据库脚本",
            targetType = "DbScript", targetId = "#id")
    public ApiResponse<DbScriptExecutionResponse> execute(@PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean confirm) {
        return ApiResponse.success(dbScriptExecutionService.execute(id, confirm));
    }

    /** 一键执行全部未同步脚本，生产环境需要 confirm=true。 */
    @PostMapping("/db-scripts/execute-all")
    @OperationLog(module = "数据库管理", type = OperationType.EXECUTE, desc = "一键执行未同步脚本")
    public ApiResponse<DbScriptBatchResult> executeAll(@RequestParam(defaultValue = "false") boolean confirm) {
        List<DbScript> scripts = dbScriptService.listAllPending();
        if (scripts.isEmpty()) {
            return ApiResponse.success(new DbScriptBatchResult(0, 0, 0, List.of()));
        }
        if (!confirm && dbScriptExecutionService.hasProductionConfig(scripts)) {
            throw new IllegalArgumentException("未同步脚本包含生产库，需要二次确认");
        }
        return ApiResponse.success(dbScriptExecutionService.executeBatch(scripts, confirm));
    }

    /** 下载单条脚本为 SQL 文件。 */
    @GetMapping("/db-scripts/{id}/download")
    public ResponseEntity<byte[]> downloadOne(@PathVariable Long id) {
        DbScript script = dbScriptService.getRequired(id);
        return sqlFile(dbScriptExportService.fileName(script), dbScriptExportService.export(List.of(script)));
    }

    /** 按当前筛选条件批量下载脚本为 SQL 文件。 */
    @GetMapping("/db-scripts/download")
    public ResponseEntity<byte[]> downloadAll(
            @RequestParam(required = false) Long databaseConfigId,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String keyword) {
        List<DbScript> scripts = dbScriptService.listForExport(databaseConfigId, status, keyword);
        return sqlFile(dbScriptExportService.batchFileName(), dbScriptExportService.export(scripts));
    }

    /** 人工重置脚本为未同步。 */
    @PostMapping("/db-scripts/{id}/reset")
    @OperationLog(module = "数据库管理", type = OperationType.RESET, desc = "重置脚本为未同步",
            targetType = "DbScript", targetId = "#id")
    public ApiResponse<DbScriptResponse> reset(@PathVariable Long id,
            @Valid @RequestBody DbScriptResetRequest request) {
        return ApiResponse.success(dbScriptService.reset(id, request.reason()));
    }

    /** 查询脚本执行历史。 */
    @GetMapping("/db-scripts/{id}/executions")
    public ApiResponse<List<DbScriptExecutionResponse>> executions(@PathVariable Long id) {
        return ApiResponse.success(dbScriptService.listExecutions(id));
    }

    /** 按发布申请查询本次发布触发的脚本执行记录。 */
    @GetMapping("/db-script-executions/by-release/{releaseApplicationId}")
    public ApiResponse<List<DbScriptExecutionResponse>> executionsByRelease(@PathVariable Long releaseApplicationId) {
        return ApiResponse.success(dbScriptExecutionService.listByReleaseApplication(releaseApplicationId));
    }

    /** 读取执行日志。 */
    @GetMapping("/db-script-executions/{id}/log")
    public ApiResponse<DbScriptLogResponse> log(@PathVariable Long id) {
        return ApiResponse.success(dbScriptService.getLog(id));
    }

    /** 下载完整执行日志。 */
    @GetMapping("/db-script-executions/{id}/log/download")
    public ResponseEntity<byte[]> downloadLog(@PathVariable Long id) {
        var execution = dbScriptService.getExecution(id);
        byte[] content = dbScriptExecutionService.readLogBytes(execution);
        String fileName = execution.getExecutionNo() == null ? "db-script.log" : execution.getExecutionNo() + ".log";
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                .contentType(MediaType.TEXT_PLAIN)
                .body(content);
    }

    /** 构造 SQL 文件下载响应，文件名做 URL 编码避免中文乱码。 */
    private ResponseEntity<byte[]> sqlFile(String fileName, byte[] content) {
        String encoded = URLEncoder.encode(fileName, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + encoded
                        + "\"; filename*=UTF-8''" + encoded)
                .contentType(MediaType.parseMediaType("text/plain;charset=UTF-8"))
                .body(content);
    }
}
