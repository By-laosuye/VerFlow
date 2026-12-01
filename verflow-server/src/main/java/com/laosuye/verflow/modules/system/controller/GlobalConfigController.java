package com.laosuye.verflow.modules.system.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.system.dto.BuildRuntimeConfigRequest;
import com.laosuye.verflow.modules.system.dto.BuildRuntimeConfigResponse;
import com.laosuye.verflow.modules.system.dto.BuildWorkspaceCheckResponse;
import com.laosuye.verflow.modules.system.service.GlobalConfigService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 全局配置接口，当前提供构建临时目录设置，后续配置项在同一接口模块内扩展。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/global-config/build-runtime")
public class GlobalConfigController {

    /** 全局配置服务。 */
    @Autowired
    private GlobalConfigService globalConfigService;

    /** 获取当前构建临时根目录。 */
    @GetMapping
    public ApiResponse<BuildRuntimeConfigResponse> getBuildRuntimeConfig() {
        return ApiResponse.success(globalConfigService.getBuildRuntimeConfig());
    }

    /** 保存构建临时根目录。 */
    @PutMapping
    @OperationLog(module = "系统配置", type = OperationType.UPDATE, desc = "保存构建运行配置",
            targetType = "SystemConfig")
    public ApiResponse<BuildRuntimeConfigResponse> saveBuildRuntimeConfig(
            @Valid @RequestBody BuildRuntimeConfigRequest request) {
        return ApiResponse.success(globalConfigService.saveBuildRuntimeConfig(request));
    }

    /** 检测当前未保存目录是否可由平台服务进程使用。 */
    @PostMapping("/directory-checks")
    public ApiResponse<BuildWorkspaceCheckResponse> checkBuildWorkspaceRoot(
            @Valid @RequestBody BuildRuntimeConfigRequest request) {
        return ApiResponse.success(globalConfigService.checkBuildWorkspaceRoot(request));
    }
}
