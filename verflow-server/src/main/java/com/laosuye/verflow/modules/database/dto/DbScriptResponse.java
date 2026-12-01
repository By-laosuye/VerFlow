package com.laosuye.verflow.modules.database.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 数据库脚本接口返回数据。
 *
 * @param id 脚本主键
 * @param scriptDate 脚本业务日期
 * @param databaseConfigId 关联数据库配置主键
 * @param databaseConfigName 关联数据库配置名称
 * @param provider 脚本提供人
 * @param sqlContent SQL 内容
 * @param status 脚本状态
 * @param executionCount 累计执行次数
 * @param lastExecutionId 最近一次执行记录主键
 * @param description 脚本说明
 * @param createTime 创建时间
 * @param updateTime 更新时间
 * @author laosuye
 */
public record DbScriptResponse(
        Long id,
        LocalDate scriptDate,
        Long databaseConfigId,
        String databaseConfigName,
        String provider,
        String sqlContent,
        String status,
        Integer executionCount,
        Long lastExecutionId,
        String description,
        LocalDateTime createTime,
        LocalDateTime updateTime) {
}
