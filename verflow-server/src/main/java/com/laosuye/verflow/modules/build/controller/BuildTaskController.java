package com.laosuye.verflow.modules.build.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.build.dto.BuildTaskCreateRequest;
import com.laosuye.verflow.modules.build.dto.BuildTaskLogResponse;
import com.laosuye.verflow.modules.build.dto.BuildTaskResponse;
import com.laosuye.verflow.modules.build.service.BuildTaskService;
import java.io.IOException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 打包任务查询、创建、取消、日志与删除接口。 @author laosuye */
@Validated @RestController @RequestMapping("/api/build-tasks")
public class BuildTaskController {
    @Autowired private BuildTaskService buildTaskService;
    @GetMapping public ApiResponse<PageResponse<BuildTaskResponse>> page(@RequestParam(required = false) Long applicationId, @RequestParam(required = false) Long environmentId, @RequestParam(required = false) String status, @RequestParam(defaultValue = "1") @Min(1) long pageNo, @RequestParam(defaultValue = "20") @Min(1) @Max(100) long pageSize) { return ApiResponse.success(buildTaskService.page(applicationId, environmentId, status, pageNo, pageSize)); }
    @PostMapping
    @OperationLog(module = "任务管理", type = OperationType.CREATE, desc = "新建打包任务",
            targetType = "BuildTask", targetId = "#result.id", targetName = "#result.taskNo")
    public ApiResponse<BuildTaskResponse> create(@Valid @RequestBody BuildTaskCreateRequest request) { return ApiResponse.success(buildTaskService.create(request)); }
    @GetMapping("/{id}") public ApiResponse<BuildTaskResponse> get(@PathVariable Long id) { return ApiResponse.success(buildTaskService.get(id)); }
    @PostMapping("/{id}/cancel")
    @OperationLog(module = "任务管理", type = OperationType.CANCEL, desc = "取消打包任务",
            targetType = "BuildTask", targetId = "#id")
    public ApiResponse<Void> cancel(@PathVariable Long id) { buildTaskService.cancel(id); return ApiResponse.success(null); }
    @GetMapping("/{id}/logs") public ApiResponse<BuildTaskLogResponse> logs(@PathVariable Long id, @RequestParam(defaultValue = "0") @Min(0) long offset) throws IOException { return ApiResponse.success(buildTaskService.readLog(id, offset)); }
    @DeleteMapping("/{id}")
    @OperationLog(module = "任务管理", type = OperationType.DELETE, desc = "删除打包任务",
            targetType = "BuildTask", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) throws IOException { buildTaskService.delete(id); return ApiResponse.success(null); }
}
