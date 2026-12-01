package com.laosuye.verflow.modules.delivery.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.delivery.dto.BuildConfigRequest;
import com.laosuye.verflow.modules.delivery.dto.BuildConfigResponse;
import com.laosuye.verflow.modules.delivery.dto.ApplicationBuildConfigSaveRequest;
import com.laosuye.verflow.modules.delivery.service.ApplicationBuildConfigService;
import com.laosuye.verflow.modules.delivery.service.BuildConfigService;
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
 * 应用受控构建配置管理接口，不提供任意命令执行能力。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/build-configs")
public class BuildConfigController {

    @Autowired
    private BuildConfigService buildConfigService;

    @Autowired
    private ApplicationBuildConfigService applicationBuildConfigService;

    /** 按应用、环境和状态分页查询构建配置。 */
    @GetMapping
    public ApiResponse<PageResponse<BuildConfigResponse>> page(
            @RequestParam(required = false) Long applicationId,
            @RequestParam(required = false) Long environmentId,
            @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(buildConfigService.page(applicationId, environmentId, status, pageNo, pageSize));
    }

    /** 查询构建配置详情。 */
    @GetMapping("/{id}")
    public ApiResponse<BuildConfigResponse> get(@PathVariable Long id) {
        return ApiResponse.success(buildConfigService.get(id));
    }

    /** 新建构建配置。 */
    @PostMapping
    @OperationLog(module = "配置管理", type = OperationType.CREATE, desc = "新建构建配置",
            targetType = "BuildConfig", targetId = "#result.id", targetName = "#result.configName")
    public ApiResponse<BuildConfigResponse> create(@Valid @RequestBody BuildConfigRequest request) {
        return ApiResponse.success(buildConfigService.create(request));
    }

    /** 新增环境打包配置并同步保存该应用的 Git 代码来源。 */
    @PostMapping("/with-source")
    @OperationLog(module = "配置管理", type = OperationType.CREATE, desc = "新建构建配置并保存代码来源",
            targetType = "BuildConfig", targetId = "#result.id", targetName = "#result.configName")
    public ApiResponse<BuildConfigResponse> createWithSource(@Valid @RequestBody ApplicationBuildConfigSaveRequest request) {
        return ApiResponse.success(applicationBuildConfigService.create(request));
    }

    /** 修改构建配置。 */
    @PutMapping("/{id}")
    @OperationLog(module = "配置管理", type = OperationType.UPDATE, desc = "修改构建配置",
            targetType = "BuildConfig", targetId = "#id", targetName = "#result.configName")
    public ApiResponse<BuildConfigResponse> update(@PathVariable Long id, @Valid @RequestBody BuildConfigRequest request) {
        return ApiResponse.success(buildConfigService.update(id, request));
    }

    /** 修改环境打包配置并同步保存该应用的 Git 代码来源。 */
    @PutMapping("/{id}/with-source")
    @OperationLog(module = "配置管理", type = OperationType.UPDATE, desc = "修改构建配置并同步代码来源",
            targetType = "BuildConfig", targetId = "#id", targetName = "#result.configName")
    public ApiResponse<BuildConfigResponse> updateWithSource(
            @PathVariable Long id, @Valid @RequestBody ApplicationBuildConfigSaveRequest request) {
        return ApiResponse.success(applicationBuildConfigService.update(id, request));
    }

    /** 启用或停用构建配置。 */
    @PutMapping("/{id}/status")
    @OperationLog(module = "配置管理", type = OperationType.STATUS, desc = "启用或停用构建配置",
            targetType = "BuildConfig", targetId = "#id")
    public ApiResponse<BuildConfigResponse> updateStatus(@PathVariable Long id, @RequestParam Integer status) {
        return ApiResponse.success(buildConfigService.updateStatus(id, status));
    }

    /** 删除构建配置。 */
    @DeleteMapping("/{id}")
    @OperationLog(module = "配置管理", type = OperationType.DELETE, desc = "删除构建配置",
            targetType = "BuildConfig", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        buildConfigService.delete(id);
        return ApiResponse.success(null);
    }

    /** 对构建配置草稿执行静态校验与预览，不写库、不执行构建。 */
    @PostMapping("/preview")
    public ApiResponse<BuildConfigResponse> preview(@Valid @RequestBody BuildConfigRequest request) {
        return ApiResponse.success(buildConfigService.preview(request));
    }
}
