package com.laosuye.verflow.modules.dashboard.dto;

import java.util.List;

/**
 * 首页看板聚合响应,一次性返回指标与分页后的任务动态。
 * 失败原因与回滚来源直接附在任务行上,页面无需额外的失败列表或环境面板。
 *
 * @param metrics 六个核心指标
 * @param applications 各应用在启用环境上的最近成功发布版本
 * @param trend 近 7 天趋势与发布成功率
 * @param tasks 当前页任务动态
 * @param taskTotal 符合当前筛选条件的任务总数
 * @param pageNo 服务端收敛后的当前页,避免页码越界时前端高亮错位
 * @param pageSize 服务端收敛后的每页条数
 * @author laosuye
 */
public record DashboardOverviewResponse(
        Metrics metrics,
        List<DashboardApplicationVersion> applications,
        DashboardTrendStats trend,
        List<DashboardRecentTask> tasks,
        long taskTotal,
        int pageNo,
        int pageSize) {

    /**
     * 看板核心指标,均由服务端在查询时按统一时间口径统计。
     *
     * @param todayBuildCount 今日创建打包任务数
     * @param todayReleaseCount 今日创建发布申请数,含回滚记录
     * @param runningTaskCount 当前执行中的打包与发布任务合计
     * @param pendingTaskCount 当前待排队的打包与发布任务合计
     * @param todayFailedCount 今日失败或超时的任务合计
     * @param enabledHostCount 启用的主机数量
     */
    public record Metrics(long todayBuildCount, long todayReleaseCount,
            long runningTaskCount, long pendingTaskCount,
            long todayFailedCount, long enabledHostCount) {
    }
}
