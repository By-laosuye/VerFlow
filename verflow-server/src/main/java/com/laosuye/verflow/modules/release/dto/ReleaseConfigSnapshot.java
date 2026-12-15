package com.laosuye.verflow.modules.release.dto;

import java.util.List;

/**
 * 发布配置快照,写入 release_application.deployment_config_snapshot_json。
 * 快照只包含发布规则与受控参数,不包含 SSH 凭证、私钥或 Token。
 *
 * @param deploymentConfigId 发布配置主键
 * @param configName 发布配置名称
 * @param applicationId 应用主键
 * @param applicationName 应用名称
 * @param applicationType 应用类型
 * @param environmentId 环境主键
 * @param environmentName 环境名称
 * @param hostGroupId 发布主机组主键
 * @param hostGroupName 发布主机组名称
 * @param databaseConfigId 关联数据库配置主键，未关联时为空
 * @param databaseConfigName 关联数据库配置名称快照
 * @param deploymentMode 发布方式
 * @param maxParallelism 最大并行主机数
 * @param backupEnabled 是否需要备份：1-备份，0-不备份并清理历史备份与临时目录；历史快照为空时按开启处理
 * @param variables 受控参数快照
 * @param scriptMode 启动脚本维护方式：0-手工维护，1-平台生成
 * @param startScriptContent 本次申请固化的启动脚本内容，手工维护模式下为空
 * @param stopScriptContent 已废弃:平台脚本改为单文件(先停后启)，新申请恒为空，仅为兼容历史快照保留
 * @author laosuye
 */
public record ReleaseConfigSnapshot(Long deploymentConfigId, String configName, Long applicationId,
        String applicationName, String applicationType, Long environmentId, String environmentName, Long hostGroupId,
        String hostGroupName, Long databaseConfigId, String databaseConfigName,
        String deploymentMode, Integer maxParallelism, Boolean backupEnabled, List<ReleaseConfigVariableSnapshot> variables,
        Integer scriptMode, String startScriptContent, String stopScriptContent) {
}