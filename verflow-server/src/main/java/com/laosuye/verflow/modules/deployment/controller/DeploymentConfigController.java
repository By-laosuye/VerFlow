package com.laosuye.verflow.modules.deployment.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.deployment.dto.DeploymentConfigRequest;
import com.laosuye.verflow.modules.deployment.dto.DeploymentConfigResponse;
import com.laosuye.verflow.modules.deployment.dto.DeploymentScriptPreviewRequest;
import com.laosuye.verflow.modules.deployment.dto.DeploymentScriptPreviewResponse;
import com.laosuye.verflow.modules.deployment.dto.DeploymentScriptValidateRequest;
import com.laosuye.verflow.modules.deployment.dto.DeploymentScriptValidateResponse;
import com.laosuye.verflow.modules.deployment.service.DeploymentConfigService;
import com.laosuye.verflow.modules.deployment.service.DeploymentScriptValidator;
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
 * 应用发布配置接口，仅维护受控规则与预览，不执行 SSH 连接或发布命令。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/deployment-configs")
public class DeploymentConfigController {

    /** 发布配置业务服务。 */
    @Autowired
    private DeploymentConfigService deploymentConfigService;

    /** 脚本静态校验服务，只解析不执行。 */
    @Autowired
    private DeploymentScriptValidator deploymentScriptValidator;

    /** 按应用、环境、状态分页查询发布配置。 */
    @GetMapping
    public ApiResponse<PageResponse<DeploymentConfigResponse>> page(@RequestParam(required = false) Long applicationId,
            @RequestParam(required = false) Long environmentId, @RequestParam(required = false) Integer status,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量必须大于0") @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(deploymentConfigService.page(applicationId, environmentId, status, pageNo, pageSize));
    }

    /** 查询发布配置详情。 */
    @GetMapping("/{id}")
    public ApiResponse<DeploymentConfigResponse> get(@PathVariable Long id) {
        return ApiResponse.success(deploymentConfigService.get(id));
    }

    /** 新建发布配置。 */
    @PostMapping
    @OperationLog(module = "配置管理", type = OperationType.CREATE, desc = "新建发布配置",
            targetType = "DeploymentConfig", targetId = "#result.id", targetName = "#result.configName")
    public ApiResponse<DeploymentConfigResponse> create(@Valid @RequestBody DeploymentConfigRequest request) {
        return ApiResponse.success(deploymentConfigService.create(request));
    }

    /** 修改发布配置。 */
    @PutMapping("/{id}")
    @OperationLog(module = "配置管理", type = OperationType.UPDATE, desc = "修改发布配置",
            targetType = "DeploymentConfig", targetId = "#id", targetName = "#result.configName")
    public ApiResponse<DeploymentConfigResponse> update(@PathVariable Long id, @Valid @RequestBody DeploymentConfigRequest request) {
        return ApiResponse.success(deploymentConfigService.update(id, request));
    }

    /** 启用或停用发布配置。 */
    @PutMapping("/{id}/status")
    @OperationLog(module = "配置管理", type = OperationType.STATUS, desc = "启用或停用发布配置",
            targetType = "DeploymentConfig", targetId = "#id")
    public ApiResponse<DeploymentConfigResponse> updateStatus(@PathVariable Long id, @RequestParam Integer status) {
        return ApiResponse.success(deploymentConfigService.updateStatus(id, status));
    }

    /** 删除发布配置。 */
    @DeleteMapping("/{id}")
    @OperationLog(module = "配置管理", type = OperationType.DELETE, desc = "删除发布配置",
            targetType = "DeploymentConfig", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        deploymentConfigService.delete(id);
        return ApiResponse.success(null);
    }

    /** 校验发布配置草稿并返回摘要，不写库、不执行远程操作。 */
    @PostMapping("/preview")
    public ApiResponse<DeploymentConfigResponse> preview(@Valid @RequestBody DeploymentConfigRequest request) {
        return ApiResponse.success(deploymentConfigService.preview(request));
    }

    /** 按当前目录与脚本参数渲染 start.sh，仅预览，不写库、不执行远程操作。 */
    @PostMapping("/script-preview")
    public ApiResponse<DeploymentScriptPreviewResponse> previewScripts(
            @Valid @RequestBody DeploymentScriptPreviewRequest request) {
        return ApiResponse.success(deploymentConfigService.previewScripts(request));
    }

    /** 校验启动脚本语法，只解析不执行，不写库、不连接主机。 */
    @PostMapping("/script-validate")
    public ApiResponse<DeploymentScriptValidateResponse> validateScript(
            @Valid @RequestBody DeploymentScriptValidateRequest request) {
        return ApiResponse.success(deploymentScriptValidator.validate(request.scriptContent()));
    }
}
