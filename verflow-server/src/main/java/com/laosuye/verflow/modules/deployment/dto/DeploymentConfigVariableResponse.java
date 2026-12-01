package com.laosuye.verflow.modules.deployment.dto;

/** 发布配置单个受控参数响应。 @author laosuye */
public record DeploymentConfigVariableResponse(Long id, String variableKey, String valueType, String plainValue,
                                               Integer sortOrder, String remark) { }
