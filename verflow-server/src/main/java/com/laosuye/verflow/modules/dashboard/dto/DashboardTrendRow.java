package com.laosuye.verflow.modules.dashboard.dto;

import java.time.LocalDate;

/**
 * 近 7 天按日聚合的原始统计行,由 MyBatis 直接映射后在服务层补齐日期。
 *
 * @param statDate 统计日期
 * @param buildCount 当日打包任务数
 * @param releaseCount 当日发布申请数
 * @param successCount 当日成功发布数
 * @param finishedCount 当日已完成的发布数,含成功、失败与超时
 * @author laosuye
 */
public record DashboardTrendRow(
        LocalDate statDate,
        long buildCount,
        long releaseCount,
        long successCount,
        long finishedCount) {
}
