package com.laosuye.verflow.modules.scheduler.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 快捷创建定时删除请求。按发布配置范围保留最近 N 份,不再绑定具体发布申请主键。
 *
 * @param requestId 前端生成的幂等请求编号
 * @param deploymentConfigId 发布配置主键,清理范围
 * @param keepCount 保留最近份数,1~1000
 * @param cronExpression Cron 时间表达式
 * @param title 任务标题,为空时取类型名称
 * @param remark 备注
 * @param enabled 是否启用,为空时默认启用
 * @author laosuye
 */
public record ScheduledTaskDeleteRequest(
        @NotBlank(message = "幂等请求编号不能为空") String requestId,
        @NotNull(message = "请选择发布配置") Long deploymentConfigId,
        @NotNull(message = "请填写保留份数") @Min(value = 1, message = "保留份数至少为1")
        @Max(value = 1000, message = "保留份数不能超过1000") Integer keepCount,
        @NotBlank(message = "Cron 时间表达式不能为空") @Size(max = 64, message = "Cron 时间表达式不能超过64字符") String cronExpression,
        @Size(max = 128, message = "任务标题不能超过128字符") String title,
        @Size(max = 500, message = "备注不能超过500字符") String remark, Boolean enabled) {
}
