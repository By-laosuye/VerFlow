package com.laosuye.verflow.modules.scheduler.dto;

import java.time.LocalDateTime;

/**
 * 定时任务执行日志响应。供详情抽屉按时间倒序展示执行历史。
 *
 * @param id 日志主键
 * @param taskId 定时任务主键
 * @param taskNo 任务编号快照
 * @param taskType 任务类型编码
 * @param triggerTime 触发时间
 * @param targetSummary 执行对象摘要
 * @param result 执行结果编码
 * @param resultLabel 执行结果展示名
 * @param failureReason 失败或跳过原因
 * @param durationMs 关键耗时,单位毫秒
 * @param detailJson 结构化执行明细 JSON
 * @author laosuye
 */
public record ScheduledTaskLogResponse(Long id, Long taskId, String taskNo, String taskType,
        LocalDateTime triggerTime, String targetSummary, String result, String resultLabel,
        String failureReason, Long durationMs, String detailJson) {
}
