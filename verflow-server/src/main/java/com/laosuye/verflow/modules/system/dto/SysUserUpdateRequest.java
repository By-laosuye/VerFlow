package com.laosuye.verflow.modules.system.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 修改系统用户请求。登录账号不可修改，仅允许调整用户名称与启用状态。
 *
 * @param displayName 用户名称
 * @param status 账号状态：1-启用，0-禁用
 * @author laosuye
 */
public record SysUserUpdateRequest(
        @NotBlank(message = "请输入用户名称")
        @Size(max = 64, message = "用户名称不能超过 64 位")
        String displayName,
        @NotNull(message = "请选择账号状态")
        Integer status) {
}
