package com.laosuye.verflow.modules.host.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 主机新增或修改请求。登录密钥在修改时允许为空，表示保留原值。
 *
 * @param hostName      主机名称
 * @param hostGroupId   所属分组主键
 * @param hostAddress   主机 IP 地址或主机名
 * @param sshPort       SSH 端口
 * @param loginUser     SSH 登录用户名
 * @param loginType     登录方式
 * @param loginSecret   密码或私钥，仅请求阶段短暂使用
 * @param tempDirectory 远端临时目录
 * @param remark        备注
 * @param status        启用状态
 * @author laosuye
 */
public record HostRequest(
        @NotBlank(message = "主机名称不能为空")
        @Size(max = 64, message = "主机名称不能超过64个字符")
        String hostName,
        @NotNull(message = "所属分组不能为空")
        Long hostGroupId,
        @NotBlank(message = "主机IP不能为空")
        @Size(max = 255, message = "主机IP不能超过255个字符")
        String hostAddress,
        @NotNull(message = "SSH端口不能为空")
        @Min(value = 1, message = "SSH端口必须在1至65535之间")
        @Max(value = 65535, message = "SSH端口必须在1至65535之间")
        Integer sshPort,
        @NotBlank(message = "SSH用户不能为空")
        @Size(max = 64, message = "SSH用户不能超过64个字符")
        String loginUser,
        @NotBlank(message = "登录方式不能为空")
        String loginType,
        String loginSecret,
        @NotBlank(message = "临时目录不能为空")
        @Size(max = 512, message = "临时目录不能超过512个字符")
        String tempDirectory,
        @Size(max = 500, message = "备注不能超过500个字符")
        String remark,
        @NotNull(message = "主机状态不能为空")
        @Min(value = 0, message = "主机状态只能为0或1")
        @Max(value = 1, message = "主机状态只能为0或1")
        Integer status) {
}
