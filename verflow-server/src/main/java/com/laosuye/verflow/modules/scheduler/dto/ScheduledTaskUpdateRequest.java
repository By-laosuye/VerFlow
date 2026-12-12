package com.laosuye.verflow.modules.scheduler.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 定时任务修改请求。仅待排队且未在重试中的任务可修改,关键执行参数不接受变更。
 *
 * @param cronExpression 新的 Cron 时间表达式
 * @param title 任务标题
 * @param remark 备注
 * @param enabled 是否启用,为空时保持原状态
 * @author laosuye
 */
public record ScheduledTaskUpdateRequest(
        @NotBlank(message = "Cron 时间表达式不能为空") @Size(max = 64, message = "Cron 时间表达式不能超过64字符") String cronExpression,
        @Size(max = 128, message = "任务标题不能超过128字符") String title,
        @Size(max = 500, message = "备注不能超过500字符") String remark, Boolean enabled) {
}
