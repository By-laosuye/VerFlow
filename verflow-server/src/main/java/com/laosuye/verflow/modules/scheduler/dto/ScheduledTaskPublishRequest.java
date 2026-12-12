package com.laosuye.verflow.modules.scheduler.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * 快捷创建定时发布请求。不再绑定既有发布申请,改为发布配置 + 打包配置 + Cron 规则。
 *
 * @param requestId 前端生成的幂等请求编号
 * @param deploymentConfigId 发布配置主键
 * @param buildConfigId 打包配置主键,在线打包来源使用
 * @param branchName 在线打包分支名称
 * @param hostIds 目标主机主键,为空时取发布配置已启用的全部主机
 * @param cronExpression Cron 时间表达式
 * @param content 发布内容
 * @param description 发布说明
 * @param title 任务标题,为空时取类型名称
 * @param remark 备注
 * @param enabled 是否启用,为空时默认启用
 * @author laosuye
 */
public record ScheduledTaskPublishRequest(
        @NotBlank(message = "幂等请求编号不能为空") String requestId,
        @NotNull(message = "请选择发布配置") Long deploymentConfigId,
        @NotNull(message = "请选择打包配置") Long buildConfigId,
        @NotBlank(message = "请填写打包分支") @Size(max = 255, message = "分支名称不能超过255字符") String branchName,
        List<Long> hostIds,
        @NotBlank(message = "Cron 时间表达式不能为空") @Size(max = 64, message = "Cron 时间表达式不能超过64字符") String cronExpression,
        @Size(max = 1000, message = "发布内容不能超过1000字符") String content,
        @Size(max = 1000, message = "发布说明不能超过1000字符") String description,
        @Size(max = 128, message = "任务标题不能超过128字符") String title,
        @Size(max = 500, message = "备注不能超过500字符") String remark, Boolean enabled) {
}
