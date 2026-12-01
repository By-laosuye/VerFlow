package com.laosuye.verflow.modules.database.dto;

import java.time.LocalDateTime;

/**
 * 数据库脚本执行记录返回数据。
 *
 * @param id 执行记录主键
 * @param scriptId 脚本主键
 * @param databaseConfigId 数据库配置主键
 * @param executionNo 执行编号
 * @param triggerType 触发方式
 * @param releaseApplicationId 发布申请主键，手动执行时为空
 * @param status 执行状态
 * @param startedTime 开始时间
 * @param endTime 结束时间
 * @param durationMs 执行耗时
 * @param executedBy 执行人用户主键
 * @param operatorName 执行人显示名称，用于事后追责
 * @param resultMessage 结果摘要
 * @author laosuye
 */
public record DbScriptExecutionResponse(
        Long id,
        Long scriptId,
        Long databaseConfigId,
        String executionNo,
        String triggerType,
        Long releaseApplicationId,
        String status,
        LocalDateTime startedTime,
        LocalDateTime endTime,
        Long durationMs,
        Long executedBy,
        String operatorName,
        String resultMessage) {
}
