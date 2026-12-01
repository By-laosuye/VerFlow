package com.laosuye.verflow.modules.release.dto;

/**
 * 新建发布申请时的发布配置级联选项,仅返回启用状态且存在可用主机的配置。
 *
 * @param deploymentConfigId 发布配置主键
 * @param configName 发布配置名称
 * @param applicationId 应用主键
 * @param applicationName 应用名称
 * @param applicationType 应用类型
 * @param environmentId 环境主键
 * @param environmentName 环境名称
 * @param databaseConfigId 关联数据库配置主键，未关联时为空
 * @param databaseConfigName 关联数据库配置名称
 * @param enabledHostCount 配置已关联且处于启用状态的主机数量
 * @author laosuye
 */
public record ReleaseConfigOptionResponse(Long deploymentConfigId, String configName, Long applicationId,
        String applicationName, String applicationType, Long environmentId, String environmentName,
        Long databaseConfigId, String databaseConfigName, Long enabledHostCount) {
}