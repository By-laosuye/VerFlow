package com.laosuye.verflow.modules.deployment.dto;

import java.util.List;

/** 发布配置列表、详情和预览响应。 @author laosuye */
public record DeploymentConfigResponse(Long id, String configName, Long applicationId,
        String applicationName, String applicationType, Long environmentId, String environmentName, Long hostGroupId,
        Long databaseConfigId, String databaseConfigName,
        String hostGroupName, Long enabledHostCount, String deploymentMode, Integer maxParallelism, Integer backupEnabled, Integer status,
        String remark, String deploymentTargetSummary, List<DeploymentConfigHostResponse> hosts,
        List<DeploymentConfigVariableResponse> variables, Integer scriptMode, DeploymentScriptConfig scriptConfig,
        String startScriptContent, String stopScriptContent) { }
