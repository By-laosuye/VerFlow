package com.laosuye.verflow.modules.application.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.application.dto.ApplicationRequest;
import com.laosuye.verflow.modules.application.dto.ApplicationResponse;
import com.laosuye.verflow.modules.application.service.ApplicationService;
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
 * 应用基础信息管理接口，不包含 Git、凭证、变量和模板配置。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/applications")
public class ApplicationController {

    /** 应用业务服务。 */
    @Autowired
    private ApplicationService applicationService;

    /** 按应用编码或名称分页查询应用。 */
    @GetMapping
    public ApiResponse<PageResponse<ApplicationResponse>> page(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(applicationService.page(keyword, pageNo, pageSize));
    }

    /** 新增应用。 */
    @PostMapping
    @OperationLog(module = "资源管理", type = OperationType.CREATE, desc = "新增应用",
            targetType = "Application", targetId = "#result.id", targetName = "#result.applicationName")
    public ApiResponse<ApplicationResponse> create(@Valid @RequestBody ApplicationRequest request) {
        return ApiResponse.success(applicationService.create(request));
    }

    /** 修改应用基础信息。 */
    @PutMapping("/{id}")
    @OperationLog(module = "资源管理", type = OperationType.UPDATE, desc = "修改应用",
            targetType = "Application", targetId = "#id", targetName = "#result.applicationName")
    public ApiResponse<ApplicationResponse> update(@PathVariable Long id, @Valid @RequestBody ApplicationRequest request) {
        return ApiResponse.success(applicationService.update(id, request));
    }

    /** 逻辑删除应用。 */
    @DeleteMapping("/{id}")
    @OperationLog(module = "资源管理", type = OperationType.DELETE, desc = "删除应用",
            targetType = "Application", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        applicationService.delete(id);
        return ApiResponse.success(null);
    }
}
