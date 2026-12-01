package com.laosuye.verflow.modules.host.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 主机分组新增或修改请求。
 *
 * @param groupName 分组名称
 * @param description 分组说明
 * @author laosuye
 */
public record HostGroupRequest(
        @NotBlank(message = "分组名称不能为空")
        @Size(max = 64, message = "分组名称不能超过64个字符")
        String groupName,
        @Size(max = 255, message = "分组说明不能超过255个字符")
        String description) {
}
