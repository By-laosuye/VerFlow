package com.laosuye.verflow.modules.release.dto;

import com.laosuye.verflow.modules.database.dto.DbScriptReleaseResult;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 发布执行详情响应,供独立进度页轮询展示。
 *
 * @param releaseApplicationId 发布申请主键
 * @param versionNo 发布版本号
 * @param taskType 任务类型:DEPLOY、ROLLBACK
 * @param rollbackFromVersion 回滚目标版本号,用于页面标注"回滚至 X"
 * @param applicationName 应用名称
 * @param applicationType 应用类型
 * @param environmentName 环境名称
 * @param deploymentConfigName 发布配置名称快照
 * @param packageName 发布包名称
 * @param packageSourceType 发布包来源编码
 * @param packageSourceLabel 发布包来源展示名称
 * @param executionNo 发布执行编号
 * @param status 申请整体状态
 * @param currentStep 当前全局步骤编码
 * @param currentStepName 当前全局步骤名称
 * @param failureReason 脱敏失败原因
 * @param startTime 开始执行时间
 * @param endTime 结束执行时间
 * @param durationSeconds 执行耗时秒数
 * @param hostCount 目标主机数
 * @param successHostCount 发布成功主机数
 * @param failedHostCount 发布失败或超时主机数
 * @param steps 全局步骤进度
 * @param dbScripts 发布触发的数据库脚本执行汇总
 * @param hosts 各主机执行进度
 * @author laosuye
 */
public record ReleaseExecutionResponse(Long releaseApplicationId, String versionNo, String taskType,
        String rollbackFromVersion, String applicationName,
        String applicationType, String environmentName, String deploymentConfigName, String packageName,
        String packageSourceType, String packageSourceLabel, String executionNo, String status, String currentStep,
        String currentStepName, String failureReason, LocalDateTime startTime, LocalDateTime endTime,
        Integer durationSeconds, int hostCount, int successHostCount, int failedHostCount,
        List<ReleaseExecutionStepResponse> steps, DbScriptReleaseResult dbScripts,
        List<ReleaseExecutionHostResponse> hosts) {
}
