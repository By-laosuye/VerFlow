package com.laosuye.verflow.modules.release.dto;

import java.time.LocalDateTime;

/**
 * 发布执行中单台主机的脱敏进度响应。
 *
 * @param hostId 主机主键
 * @param hostName 主机名称快照
 * @param hostAddress 主机地址快照
 * @param status 主机发布状态:待排队、执行中、成功、失败、已取消、超时
 * @param currentStep 当前或最后执行的步骤编码
 * @param currentStepName 当前或最后执行的步骤名称
 * @param backupPath 相对部署根目录的受控备份路径
 * @param failureReason 脱敏失败原因
 * @param startTime 主机开始时间
 * @param endTime 主机结束时间
 * @param durationSeconds 主机耗时秒数
 * @author laosuye
 */
public record ReleaseExecutionHostResponse(Long hostId, String hostName, String hostAddress, String status,
        String currentStep, String currentStepName, String backupPath, String failureReason,
        LocalDateTime startTime, LocalDateTime endTime, Integer durationSeconds) {
}
