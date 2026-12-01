package com.laosuye.verflow.modules.deployment.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 发布配置单个受控参数请求。 @author laosuye */
public record DeploymentConfigVariableRequest(
        @NotBlank(message = "发布参数键不能为空") @Size(max = 64, message = "发布参数键不能超过64个字符") String variableKey,
        @NotBlank(message = "发布参数类型不能为空") @Size(max = 32, message = "发布参数类型不能超过32个字符") String valueType,
        @Size(max = 1000, message = "发布参数值不能超过1000个字符") String plainValue,
        @NotNull(message = "发布参数顺序不能为空") Integer sortOrder,
        @Size(max = 255, message = "发布参数说明不能超过255个字符") String remark) { }
