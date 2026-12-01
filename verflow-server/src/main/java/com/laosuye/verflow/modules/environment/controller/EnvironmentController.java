package com.laosuye.verflow.modules.environment.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.environment.dto.EnvironmentRequest;
import com.laosuye.verflow.modules.environment.dto.EnvironmentResponse;
import com.laosuye.verflow.modules.environment.service.EnvironmentService;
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
 * 部署环境基础配置接口，不包含主机组、变量和通知配置。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/environments")
public class EnvironmentController {

    /** 环境业务服务。 */
    @Autowired
    private EnvironmentService environmentService;

    /** 按环境编码或名称分页查询环境。 */
    @GetMapping
    public ApiResponse<PageResponse<EnvironmentResponse>> page(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(environmentService.page(keyword, pageNo, pageSize));
    }

    /** 新增环境。 */
    @PostMapping
    @OperationLog(module = "资源管理", type = OperationType.CREATE, desc = "新增环境",
            targetType = "Environment", targetId = "#result.id", targetName = "#result.environmentName")
    public ApiResponse<EnvironmentResponse> create(@Valid @RequestBody EnvironmentRequest request) {
        return ApiResponse.success(environmentService.create(request));
    }

    /** 修改环境基础信息。 */
    @PutMapping("/{id}")
    @OperationLog(module = "资源管理", type = OperationType.UPDATE, desc = "修改环境",
            targetType = "Environment", targetId = "#id", targetName = "#result.environmentName")
    public ApiResponse<EnvironmentResponse> update(@PathVariable Long id, @Valid @RequestBody EnvironmentRequest request) {
        return ApiResponse.success(environmentService.update(id, request));
    }

    /** 逻辑删除环境。 */
    @DeleteMapping("/{id}")
    @OperationLog(module = "资源管理", type = OperationType.DELETE, desc = "删除环境",
            targetType = "Environment", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        environmentService.delete(id);
        return ApiResponse.success(null);
    }
}
