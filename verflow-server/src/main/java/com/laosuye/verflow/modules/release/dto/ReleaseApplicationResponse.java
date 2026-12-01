package com.laosuye.verflow.modules.release.dto;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 发布申请列表响应,仅包含展示与追溯所需的非敏感快照信息。
 *
 * @param id 主键
 * @param versionNo 发布版本号
 * @param taskType 任务类型:DEPLOY、ROLLBACK
 * @param rollbackFromId 回滚目标发布记录主键
 * @param rollbackFromVersion 回滚目标发布记录的版本号快照
 * @param applicationId 应用主键
 * @param applicationName 应用名称快照
 * @param applicationType 应用类型快照
 * @param environmentId 环境主键
 * @param environmentName 环境名称快照
 * @param deploymentConfigId 原始发布配置主键
 * @param deploymentConfigName 发布配置名称快照
 * @param databaseConfigId 关联数据库配置主键快照，未关联时为空
 * @param databaseConfigName 关联数据库配置名称快照
 * @param hostCount 本次发布选定的主机数量
 * @param hosts 本次发布选定的主机快照
 * @param packageSourceType 发布包来源编码
 * @param packageSourceLabel 发布包来源名称
 * @param packageName 发布包文件名快照
 * @param packageSize 发布包字节大小
 * @param packageSha256 发布包 SHA-256 校验值
 * @param artifactId 引用的构建产物主键
 * @param buildConfigId 在线打包使用的构建配置主键
 * @param branchName 在线打包分支名称
 * @param commitId 在线打包提交号快照
 * @param commitMessage 在线打包提交说明快照
 * @param commitAuthor 在线打包提交作者快照
 * @param commitTime 在线打包提交时间快照
 * @param status 统一任务状态取值
 * @param statusLabel 状态展示文案
 * @param content 发布内容
 * @param description 发布说明
 * @param rollbackDescription 回滚说明
 * @param executionNo 最近一次执行编号,未执行时为空
 * @param hasLog 是否存在可查看的执行日志
 * @param durationSeconds 最近一次执行耗时,未执行时为空
 * @param operatorName 申请创建人显示名称,用于事后追责
 * @param createTime 申请创建时间
 * @author laosuye
 */
public record ReleaseApplicationResponse(
        Long id,
        String versionNo,
        String taskType,
        Long rollbackFromId,
        String rollbackFromVersion,
        Long applicationId,
        String applicationName,
        String applicationType,
        Long environmentId,
        String environmentName,
        Long deploymentConfigId,
        String deploymentConfigName,
        Long databaseConfigId,
        String databaseConfigName,
        Integer hostCount,
        List<ReleaseHostSnapshotResponse> hosts,
        String packageSourceType,
        String packageSourceLabel,
        String packageName,
        Long packageSize,
        String packageSha256,
        Long artifactId,
        Long buildConfigId,
        String branchName,
        String commitId,
        String commitMessage,
        String commitAuthor,
        LocalDateTime commitTime,
        String status,
        String statusLabel,
        String content,
        String description,
        String rollbackDescription,
        String executionNo,
        Boolean hasLog,
        Integer durationSeconds,
        String operatorName,
        LocalDateTime createTime) {
}