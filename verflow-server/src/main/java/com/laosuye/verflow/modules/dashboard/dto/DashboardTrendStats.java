package com.laosuye.verflow.modules.dashboard.dto;

import java.util.List;

/**
 * 近 7 天趋势与发布成功率聚合结果。
 *
 * @param days 按日期升序排列的 7 天数据,无任务日期补零
 * @param successRate 近 7 天发布成功率,取整数百分比;无已完成发布时为空
 * @param finishedReleaseCount 近 7 天已完成的发布数,作为成功率分母
 * @param successReleaseCount 近 7 天成功的发布数
 * @author laosuye
 */
public record DashboardTrendStats(
        List<DashboardTrendDay> days,
        Integer successRate,
        long finishedReleaseCount,
        long successReleaseCount) {
}
