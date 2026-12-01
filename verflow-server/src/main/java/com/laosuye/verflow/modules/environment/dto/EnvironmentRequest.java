package com.laosuye.verflow.modules.environment.dto;

import jakarta.validation.constraints.*;

/**
 * 环境新增或修改请求。
 *
 * @param environmentCode 环境编码，创建后不可修改
 * @param environmentName 环境名称
 * @param springProfile 可选的 Spring Profile 启动参数
 * @param status 环境状态
 * @param description 环境说明
 * @author laosuye
 */
public record EnvironmentRequest(
        @NotBlank(message = "环境编码不能为空")
        @Pattern(regexp = "^[a-z][a-z0-9-]{0,31}$", message = "环境编码仅支持小写字母、数字和连字符，且必须以字母开头")
        String environmentCode,
        @NotBlank(message = "环境名称不能为空")
        @Size(max = 64, message = "环境名称不能超过64个字符")
        String environmentName,
        @Pattern(regexp = "^$|^-Dspring\\.profiles\\.active=[A-Za-z0-9][A-Za-z0-9._-]{0,63}$", message = "Spring Profile 参数格式不合法")
        String springProfile,
        @NotNull(message = "环境状态不能为空")
        @Min(value = 0, message = "环境状态只能为0或1")
        @Max(value = 1, message = "环境状态只能为0或1")
        Integer status,
        @Size(max = 255, message = "环境说明不能超过255个字符")
        String description) {
}
