package com.laosuye.verflow.modules.system.controller;

import com.laosuye.verflow.common.annotation.OperationLog;
import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.common.api.PageResponse;
import com.laosuye.verflow.common.enums.OperationType;
import com.laosuye.verflow.common.support.CurrentUserProvider;
import com.laosuye.verflow.modules.system.dto.ChangePasswordRequest;
import com.laosuye.verflow.modules.system.dto.SysUserCreateRequest;
import com.laosuye.verflow.modules.system.dto.SysUserPasswordRequest;
import com.laosuye.verflow.modules.system.dto.SysUserResponse;
import com.laosuye.verflow.modules.system.dto.SysUserUpdateRequest;
import com.laosuye.verflow.modules.system.service.SysUserService;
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
 * 系统用户管理接口。所有登录用户均可访问，不做角色区分；账号用于区分操作人。
 *
 * @author laosuye
 */
@Validated
@RestController
@RequestMapping("/api/users")
public class SysUserController {

    @Autowired
    private SysUserService sysUserService;
    /** 当前登录用户提供者，用于本人改密时确定操作对象。 */
    @Autowired
    private CurrentUserProvider currentUserProvider;

    /** 分页查询用户列表。 */
    @GetMapping
    public ApiResponse<PageResponse<SysUserResponse>> page(
            @RequestParam(defaultValue = "1") @Min(value = 1, message = "页码必须大于0") long pageNo,
            @RequestParam(defaultValue = "20") @Min(value = 1, message = "每页数量必须大于0")
            @Max(value = 100, message = "每页数量不能超过100") long pageSize) {
        return ApiResponse.success(sysUserService.page(pageNo, pageSize));
    }

    /** 新增用户。 */
    @PostMapping
    @OperationLog(module = "用户管理", type = OperationType.CREATE, desc = "新增用户",
            targetType = "SysUser", targetId = "#result.id", targetName = "#result.username")
    public ApiResponse<SysUserResponse> create(@Valid @RequestBody SysUserCreateRequest request) {
        return ApiResponse.success(sysUserService.create(request));
    }

    /** 修改用户名称与启用状态。 */
    @PutMapping("/{id}")
    @OperationLog(module = "用户管理", type = OperationType.UPDATE, desc = "修改用户",
            targetType = "SysUser", targetId = "#id", targetName = "#result.username")
    public ApiResponse<SysUserResponse> update(@PathVariable Long id,
            @Valid @RequestBody SysUserUpdateRequest request) {
        return ApiResponse.success(sysUserService.update(id, request));
    }

    /** 重置用户密码。 */
    @PutMapping("/{id}/password")
    @OperationLog(module = "用户管理", type = OperationType.UPDATE, desc = "重置用户密码",
            targetType = "SysUser", targetId = "#id", includeRequest = false)
    public ApiResponse<Void> resetPassword(@PathVariable Long id,
            @Valid @RequestBody SysUserPasswordRequest request) {
        sysUserService.resetPassword(id, request);
        return ApiResponse.success(null);
    }

    /**
     * 修改本人密码。用户主键取自登录上下文，接口不接收可指定他人的主键；
     * 请求体不写入操作日志，避免密码明文进入审计记录。
     */
    @PutMapping("/me/password")
    @OperationLog(module = "用户管理", type = OperationType.UPDATE, desc = "修改本人密码",
            targetType = "SysUser", includeRequest = false)
    public ApiResponse<Void> changeMyPassword(@Valid @RequestBody ChangePasswordRequest request) {
        sysUserService.changePassword(currentUserProvider.getCurrentUserId(), request);
        return ApiResponse.success(null);
    }

    /** 逻辑删除用户。 */
    @DeleteMapping("/{id}")
    @OperationLog(module = "用户管理", type = OperationType.DELETE, desc = "删除用户",
            targetType = "SysUser", targetId = "#id")
    public ApiResponse<Void> delete(@PathVariable Long id) {
        sysUserService.delete(id);
        return ApiResponse.success(null);
    }
}
