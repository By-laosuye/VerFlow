package com.laosuye.verflow.modules.dashboard.dto;

import java.time.LocalDate;

/**
 * 近 7 天单日趋势,无任务日期由服务端补零。
 *
 * @param statDate 统计日期
 * @param buildCount 当日创建的打包任务数
 * @param releaseCount 当日创建的发布申请数,含回滚记录
 * @author laosuye
 */
public record DashboardTrendDay(
        LocalDate statDate,
        long buildCount,
        long releaseCount) {
}
