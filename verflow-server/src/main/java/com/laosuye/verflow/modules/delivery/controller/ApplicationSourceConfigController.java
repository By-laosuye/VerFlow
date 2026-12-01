package com.laosuye.verflow.modules.delivery.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.delivery.dto.ApplicationSourceConfigRequest;
import com.laosuye.verflow.modules.delivery.dto.ApplicationSourceConfigResponse;
import com.laosuye.verflow.modules.delivery.dto.GitBranchQueryRequest;
import com.laosuye.verflow.modules.delivery.dto.GitBranchQueryResponse;
import com.laosuye.verflow.modules.delivery.dto.GitConnectionTestResponse;
import com.laosuye.verflow.modules.delivery.dto.GitConnectionTestRequest;
import com.laosuye.verflow.modules.delivery.service.ApplicationSourceConfigService;
import com.laosuye.verflow.modules.delivery.service.GitBranchService;
import com.laosuye.verflow.modules.delivery.service.GitConnectionTestService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 应用 Git 代码来源配置接口。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/applications/{applicationId}/source-config")
public class ApplicationSourceConfigController {

    @Autowired
    private ApplicationSourceConfigService applicationSourceConfigService;

    /** Git 仓库连通性测试服务。 */
    @Autowired
    private GitConnectionTestService gitConnectionTestService;

    /** Git 远程分支读取服务。 */
    @Autowired
    private GitBranchService gitBranchService;

    /** 查询指定应用的代码来源配置。 */
    @GetMapping
    public ApiResponse<ApplicationSourceConfigResponse> get(@PathVariable Long applicationId) {
        return ApiResponse.success(applicationSourceConfigService.getByApplicationId(applicationId));
    }

    /** 新增或修改指定应用唯一的代码来源配置。 */
    @PutMapping
    @OperationLog(module = "配置管理", type = OperationType.UPDATE, desc = "保存代码来源配置",
            targetId = "#applicationId")
    public ApiResponse<ApplicationSourceConfigResponse> save(
            @PathVariable Long applicationId,
            @Valid @RequestBody ApplicationSourceConfigRequest request) {
        return ApiResponse.success(applicationSourceConfigService.save(applicationId, request));
    }

    /** 使用已保存的仓库地址和凭证测试 Git 服务连通性与认证。 */
    @PostMapping("/connection-tests")
    public ApiResponse<GitConnectionTestResponse> connectionTest(@PathVariable Long applicationId) {
        return ApiResponse.success(gitConnectionTestService.test(applicationId));
    }

    /** 使用当前代码来源表单草稿测试 Git 服务，不保存应用代码来源配置。 */
    @PostMapping("/connection-tests/draft")
    public ApiResponse<GitConnectionTestResponse> connectionTestDraft(
            @PathVariable Long applicationId,
            @Valid @RequestBody GitConnectionTestRequest request) {
        return ApiResponse.success(gitConnectionTestService.testDraft(applicationId, request));
    }

    /** 依据当前仓库地址和凭证草稿读取远程分支，不保存代码来源配置。 */
    @PostMapping("/branches")
    public ApiResponse<GitBranchQueryResponse> branches(
            @PathVariable Long applicationId,
            @Valid @RequestBody GitBranchQueryRequest request) {
        // 确认应用存在，避免借由任意路径调用分支查询接口。
        applicationSourceConfigService.getByApplicationId(applicationId);
        return ApiResponse.success(gitBranchService.listBranches(request));
    }
}
