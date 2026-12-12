package com.laosuye.verflow.modules.scheduler.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 定时任务通用创建请求。快捷入口也转换为本请求后走同一套校验,避免两条创建链路分叉。
 *
 * @param requestId 前端生成的幂等请求编号,用于创建幂等
 * @param taskType 任务类型编码,由业务模块处理器声明
 * @param cronExpression Cron 时间表达式,Spring 6 位格式
 * @param scopeType 任务范围类型,如 DEPLOYMENT_CONFIG
 * @param scopeId 任务范围主键,如发布配置主键
 * @param title 任务标题
 * @param payloadJson 执行参数快照 JSON
 * @param remark 备注
 * @param enabled 是否启用,为空时默认启用
 * @author laosuye
 */
public record ScheduledTaskCreateRequest(
        @NotBlank(message = "幂等请求编号不能为空") @Size(max = 128, message = "幂等请求编号不能超过128字符") String requestId,
        @NotBlank(message = "任务类型不能为空") @Size(max = 32, message = "任务类型不能超过32字符") String taskType,
        @NotBlank(message = "Cron 时间表达式不能为空") @Size(max = 64, message = "Cron 时间表达式不能超过64字符") String cronExpression,
        @Size(max = 32, message = "任务范围类型不能超过32字符") String scopeType,
        Long scopeId,
        @Size(max = 128, message = "任务标题不能超过128字符") String title,
        String payloadJson,
        @Size(max = 500, message = "备注不能超过500字符") String remark, Boolean enabled) {
}
