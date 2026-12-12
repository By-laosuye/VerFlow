package com.laosuye.verflow.modules.scheduler.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.scheduler.dto.ScheduledTaskCreateRequest;
import com.laosuye.verflow.modules.scheduler.dto.ScheduledTaskDeleteRequest;
import com.laosuye.verflow.modules.scheduler.dto.ScheduledTaskLogResponse;
import com.laosuye.verflow.modules.scheduler.dto.ScheduledTaskPublishRequest;
import com.laosuye.verflow.modules.scheduler.dto.ScheduledTaskResponse;
import com.laosuye.verflow.modules.scheduler.dto.ScheduledTaskUpdateRequest;
import com.laosuye.verflow.modules.scheduler.service.ScheduledTaskDispatcher;
import com.laosuye.verflow.modules.scheduler.service.ScheduledTaskLogService;
import com.laosuye.verflow.modules.scheduler.service.ScheduledTaskService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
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
 * 定时任务接口,提供通用创建、发布/删除快捷创建、列表、详情、修改、取消、重试与记录删除。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/scheduled-tasks")
public class ScheduledTaskController {

    /** 定时任务业务服务。 */
    @Autowired
    private ScheduledTaskService scheduledTaskService;
    /** 定时任务执行日志服务。 */
    @Autowired
    private ScheduledTaskLogService scheduledTaskLogService;
    /** 定时任务派发器,手动立即执行复用到期扫描的派发链路。 */
    @Autowired
    private ScheduledTaskDispatcher scheduledTaskDispatcher;

    /**
     * 分页查询定时任务,支持任务类型、调度状态、任务范围与创建人筛选。
     */
    @GetMapping
    public ApiResponse<PageResponse<ScheduledTaskResponse>> page(
            @RequestParam(required = false) String taskNo,
            @RequestParam(required = false) String taskType,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) Long scopeId,
            @RequestParam(required = false) Long creatorUserId,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(
                scheduledTaskService.page(taskNo, taskType, status, scopeId, creatorUserId, pageNo, pageSize));
    }

    /** 查询定时任务详情,含 Cron、下次触发时间与执行结果摘要。路径参数可传主键或任务编号。 */
    @GetMapping("/{id}")
    public ApiResponse<ScheduledTaskResponse> detail(@PathVariable String id) {
        return ApiResponse.success(scheduledTaskService.getByIdOrTaskNo(id));
    }

    /** 按任务分页查询执行日志,按触发时间倒序。 */
    @GetMapping("/{id}/logs")
    public ApiResponse<PageResponse<ScheduledTaskLogResponse>> logs(@PathVariable Long id,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(scheduledTaskLogService.page(id, pageNo, pageSize));
    }

    /** 通用创建定时任务,任务类型由已注册的处理器提供。 */
    @PostMapping
    @OperationLog(module = "定时任务", type = OperationType.CREATE, desc = "创建定时任务",
            targetType = "ScheduledTask", targetId = "#result.id", targetName = "#result.title")
    public ApiResponse<ScheduledTaskResponse> create(@Valid @RequestBody ScheduledTaskCreateRequest request) {
        return ApiResponse.success(scheduledTaskService.create(request));
    }

    /** 创建定时发布,任务保存发布配置、打包配置、分支与 Cron,到期自动创建申请并执行。 */
    @PostMapping("/release-publish")
    @OperationLog(module = "定时任务", type = OperationType.CREATE, desc = "创建定时发布任务",
            targetType = "ScheduledTask", targetId = "#result.id", targetName = "#result.title")
    public ApiResponse<ScheduledTaskResponse> createReleasePublish(
            @Valid @RequestBody ScheduledTaskPublishRequest request) {
        return ApiResponse.success(scheduledTaskService.createReleasePublish(request));
    }

    /** 创建定时删除,按发布配置范围保留最近 N 份,到期自动清理。 */
    @PostMapping("/release-delete")
    @OperationLog(module = "定时任务", type = OperationType.CREATE, desc = "创建定时删除任务",
            targetType = "ScheduledTask", targetId = "#result.id", targetName = "#result.title")
    public ApiResponse<ScheduledTaskResponse> createReleaseDelete(
            @Valid @RequestBody ScheduledTaskDeleteRequest request) {
        return ApiResponse.success(scheduledTaskService.createReleaseDelete(request));
    }

    /** 修改待执行任务的 Cron、标题与备注,修改后重算下次触发时间。 */
    @PutMapping("/{id}")
    @OperationLog(module = "定时任务", type = OperationType.UPDATE, desc = "修改定时任务",
            targetType = "ScheduledTask", targetId = "#id")
    public ApiResponse<ScheduledTaskResponse> update(@PathVariable Long id,
            @Valid @RequestBody ScheduledTaskUpdateRequest request) {
        return ApiResponse.success(scheduledTaskService.update(id, request));
    }

    /** 启用或停用定时任务,停用后不再参与到期扫描,启用后按原 Cron 继续。 */
    @PostMapping("/{id}/enabled")
    @OperationLog(module = "定时任务", type = OperationType.UPDATE, desc = "切换定时任务启用状态",
            targetType = "ScheduledTask", targetId = "#id")
    public ApiResponse<ScheduledTaskResponse> setEnabled(@PathVariable Long id,
            @RequestParam Boolean enabled) {
        return ApiResponse.success(scheduledTaskService.setEnabled(id, enabled));
    }

    /** 取消待执行任务,已派发或已终态的任务不可取消。 */
    @PostMapping("/{id}/cancel")
    @OperationLog(module = "定时任务", type = OperationType.CANCEL, desc = "取消定时任务",
            targetType = "ScheduledTask", targetId = "#id")
    public ApiResponse<Void> cancel(@PathVariable Long id) {
        scheduledTaskService.cancel(id);
        return ApiResponse.success(null);
    }

    /** 手动重试失败任务,重置重试计数并立即重新排队。 */
    @PostMapping("/{id}/retry")
    @OperationLog(module = "定时任务", type = OperationType.EXECUTE, desc = "手动重试定时任务",
            targetType = "ScheduledTask", targetId = "#id")
    public ApiResponse<ScheduledTaskResponse> retry(@PathVariable Long id) {
        return ApiResponse.success(scheduledTaskService.retry(id));
    }

    /** 手动立即执行一次,不等待 Cron 触发;执行日志、消息与结果回写与定时触发一致。 */
    @PostMapping("/{id}/run")
    @OperationLog(module = "定时任务", type = OperationType.EXECUTE, desc = "手动执行定时任务",
            targetType = "ScheduledTask", targetId = "#id")
    public ApiResponse<Void> runOnce(@PathVariable Long id) {
        scheduledTaskDispatcher.runOnce(id);
        return ApiResponse.success(null);
    }

    /** 删除定时任务记录本身,仅终态任务可删,不影响业务记录。 */
    @DeleteMapping("/{id}")
    @OperationLog(module = "定时任务", type = OperationType.DELETE, desc = "删除定时任务记录",
            targetType = "ScheduledTask", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        scheduledTaskService.deleteTask(id);
        return ApiResponse.success(null);
    }
}
