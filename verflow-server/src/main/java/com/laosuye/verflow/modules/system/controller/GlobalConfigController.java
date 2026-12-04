package com.laosuye.verflow.modules.system.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.system.dto.BuildRuntimeConfigRequest;
import com.laosuye.verflow.modules.system.dto.BuildRuntimeConfigResponse;
import com.laosuye.verflow.modules.system.dto.BuildWorkspaceCheckResponse;
import com.laosuye.verflow.modules.system.dto.JavaHomeCheckRequest;
import com.laosuye.verflow.modules.system.dto.JavaHomeCheckResponse;
import com.laosuye.verflow.modules.system.dto.JavaHomeScanResponse;
import com.laosuye.verflow.modules.system.service.BuildJavaHomeScanner;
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

    /** 本机 JDK 扫描服务。 */
    @Autowired
    private BuildJavaHomeScanner buildJavaHomeScanner;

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

    /** 检测未保存的构建 JDK 路径是否可执行，并返回识别到的主版本号。 */
    @PostMapping("/java-home-checks")
    public ApiResponse<JavaHomeCheckResponse> checkJavaHome(@Valid @RequestBody JavaHomeCheckRequest request) {
        return ApiResponse.success(globalConfigService.checkJavaHome(request.javaHome()));
    }

    /** 扫描本机已安装的 JDK，供页面直接选择，避免手工输入路径出错。 */
    @GetMapping("/java-home-options")
    public ApiResponse<JavaHomeScanResponse> scanJavaHomes() {
        return ApiResponse.success(buildJavaHomeScanner.scan());
    }
}
