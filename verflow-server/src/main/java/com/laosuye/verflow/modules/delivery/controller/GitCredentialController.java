package com.laosuye.verflow.modules.delivery.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.modules.delivery.dto.GitCredentialRequest;
import com.laosuye.verflow.modules.delivery.dto.GitCredentialResponse;
import com.laosuye.verflow.modules.delivery.service.GitCredentialService;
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
 * Git 凭证管理接口，返回可编辑的登录名，但绝不返回密码、私钥等敏感内容。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/git-credentials")
public class GitCredentialController {

    @Autowired
    private GitCredentialService gitCredentialService;

    /** 分页查询 Git 凭证。 */
    @GetMapping
    public ApiResponse<PageResponse<GitCredentialResponse>> page(
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "10") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(gitCredentialService.page(keyword, pageNo, pageSize));
    }

    /** 查询可选择的启用 Git 凭证。 */
    @GetMapping("/enabled")
    public ApiResponse<java.util.List<GitCredentialResponse>> listEnabled() {
        return ApiResponse.success(gitCredentialService.listEnabled());
    }

    /** 新增 Git 凭证。 */
    @PostMapping
    @OperationLog(module = "配置管理", type = OperationType.CREATE, desc = "新增 Git 凭证",
            targetType = "GitCredential", targetId = "#result.id", targetName = "#result.credentialName",
            includeRequest = false)
    public ApiResponse<GitCredentialResponse> create(@Valid @RequestBody GitCredentialRequest request) {
        return ApiResponse.success(gitCredentialService.create(request));
    }

    /** 修改 Git 凭证。 */
    @PutMapping("/{id}")
    @OperationLog(module = "配置管理", type = OperationType.UPDATE, desc = "修改 Git 凭证",
            targetType = "GitCredential", targetId = "#id", targetName = "#result.credentialName",
            includeRequest = false)
    public ApiResponse<GitCredentialResponse> update(@PathVariable Long id, @Valid @RequestBody GitCredentialRequest request) {
        return ApiResponse.success(gitCredentialService.update(id, request));
    }

    /** 删除未被代码来源引用的 Git 凭证。 */
    @DeleteMapping("/{id}")
    @OperationLog(module = "配置管理", type = OperationType.DELETE, desc = "删除 Git 凭证",
            targetType = "GitCredential", targetId = "#id", includeRequest = false)
    public ApiResponse<Void> delete(@PathVariable Long id) {
        gitCredentialService.delete(id);
        return ApiResponse.success(null);
    }
}
