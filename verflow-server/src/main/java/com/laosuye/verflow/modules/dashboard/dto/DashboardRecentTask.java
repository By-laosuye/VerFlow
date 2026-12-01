package com.laosuye.verflow.modules.dashboard.dto;

import java.time.LocalDateTime;

/**
 * 看板最近任务行,由打包任务与发布申请合并而来,两类任务共用同一展示结构。
 *
 * @param taskType 任务类型:BUILD-打包,DEPLOY-发布,ROLLBACK-回滚
 * @param refId 源记录主键,用于跳转详情
 * @param identifier 任务标识:打包任务号或发布版本号
 * @param applicationName 应用名称快照
 * @param environmentName 环境名称快照
 * @param status 统一任务状态
 * @param createTime 任务创建时间
 * @param durationSeconds 执行耗时秒数,未结束为空
 * @param failureReason 失败或超时摘要,仅该状态有值
 * @param rollbackFromVersion 回滚目标版本号,仅回滚记录有值
 * @param remark 说明:打包取构建分支,发布取发布内容,供失败/回滚以外任务展示
 * @author laosuye
 */
public record DashboardRecentTask(String taskType, Long refId, String identifier,
        String applicationName, String environmentName, String status, LocalDateTime createTime,
        Integer durationSeconds, String failureReason, String rollbackFromVersion, String remark) {
}
