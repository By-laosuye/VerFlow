package com.laosuye.verflow.modules.scheduler.dto;

import java.time.LocalDateTime;

/**
 * 定时任务列表与详情响应。同时展示调度状态与业务状态,避免用户混淆。
 * V3 起任务按 Cron 周期运行,列表以 nextFireTime 为主要时间字段;
 * scheduledTime / bizType / bizId 保留用于兼容历史单次任务数据。
 *
 * @param id 任务主键
 * @param taskNo 任务编号
 * @param taskType 任务类型编码
 * @param taskTypeLabel 任务类型展示名称
 * @param title 任务标题
 * @param bizType 业务对象类型,历史字段
 * @param bizId 业务对象主键,历史字段
 * @param scheduledTime 历史单次任务计划执行时间
 * @param cronExpression Cron 时间表达式
 * @param nextFireTime 下次触发时间,周期任务的核心时间字段
 * @param lastFireTime 最近一次实际触发时间
 * @param scopeType 任务范围类型,如 DEPLOYMENT_CONFIG
 * @param scopeId 任务范围主键,如发布配置主键
 * @param status 调度状态取值
 * @param statusLabel 调度状态展示名称
 * @param bizStatusLabel 业务状态展示名称,由业务模块处理器提供,与调度状态分列展示
 * @param retryCount 已重试次数
 * @param maxRetry 最大重试次数
 * @param nextRetryTime 下次重试时间
 * @param lastExecuteTime 最近一次实际派发时间
 * @param finishTime 终态时间
 * @param executionNo 关联业务执行编号
 * @param resultJson 执行结果摘要 JSON
 * @param lastError 失败原因摘要
 * @param creatorName 创建人显示名称
 * @param createTime 创建时间
 * @param remark 备注
 * @param enabled 是否启用,停用后不参与触发
 * @author laosuye
 */
public record ScheduledTaskResponse(Long id, String taskNo, String taskType, String taskTypeLabel, String title,
        String bizType, Long bizId, LocalDateTime scheduledTime, String cronExpression, LocalDateTime nextFireTime,
        LocalDateTime lastFireTime, String scopeType, Long scopeId, String status, String statusLabel,
        String bizStatusLabel, Integer retryCount, Integer maxRetry, LocalDateTime nextRetryTime,
        LocalDateTime lastExecuteTime, LocalDateTime finishTime, String executionNo, String resultJson,
        String lastError, String creatorName, LocalDateTime createTime, String remark, Boolean enabled) {
}
