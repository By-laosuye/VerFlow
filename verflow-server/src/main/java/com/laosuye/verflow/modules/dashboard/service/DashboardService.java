package com.laosuye.verflow.modules.dashboard.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.laosuye.verflow.modules.dashboard.dto.DashboardApplicationVersion;
import com.laosuye.verflow.modules.dashboard.dto.DashboardOverviewResponse;
import com.laosuye.verflow.modules.dashboard.dto.DashboardRecentTask;
import com.laosuye.verflow.modules.dashboard.dto.DashboardStatRow;
import com.laosuye.verflow.modules.dashboard.dto.DashboardTrendDay;
import com.laosuye.verflow.modules.dashboard.dto.DashboardTrendRow;
import com.laosuye.verflow.modules.dashboard.dto.DashboardTrendStats;
import com.laosuye.verflow.modules.dashboard.mapper.DashboardMapper;
import com.laosuye.verflow.modules.host.entity.Host;
import com.laosuye.verflow.modules.host.mapper.HostMapper;
import jakarta.annotation.Resource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 首页看板业务服务,把两表统计结果归集为固定口径的指标并组装聚合响应。
 *
 * @author laosuye
 */
@Service
public class DashboardService {

    /** 每页条数上限,防止接口被过大 pageSize 拖慢。 */
    private static final int MAX_PAGE_SIZE = 100;
    /** 趋势图窗口天数,含当天。 */
    private static final int TREND_DAYS = 7;
    /** 打包任务来源标识,与看板 XML 中的字面量保持一致。 */
    private static final String SOURCE_BUILD = "BUILD";
    /** 执行中状态,与全系统统一任务状态一致。 */
    private static final String STATUS_RUNNING = "执行中";
    /** 待排队状态。 */
    private static final String STATUS_PENDING = "待排队";
    /** 失败状态。 */
    private static final String STATUS_FAILED = "失败";
    /** 超时状态,与失败一并计入异常指标。 */
    private static final String STATUS_TIMEOUT = "超时";

    /** 看板聚合查询 Mapper。 */
    @Resource
    private DashboardMapper dashboardMapper;
    /** 主机 Mapper,用于统计启用主机数量。 */
    @Resource
    private HostMapper hostMapper;

    /**
     * 查询看板全部数据。今日零点由服务端生成,避免应用与数据库时区差异导致跨日偏差。
     *
     * @param pageNo 页码,从 1 开始,服务端收敛到合法范围
     * @param pageSize 每页条数,服务端限制在 1~100
     * @param onlyFailed 是否只看失败或超时任务
     * @return 看板聚合响应
     */
    public DashboardOverviewResponse overview(int pageNo, int pageSize, boolean onlyFailed) {
        LocalDate today = LocalDate.now();
        LocalDateTime todayStart = today.atStartOfDay();
        List<DashboardStatRow> stats = dashboardMapper.selectStatusStats(todayStart);

        long todayBuild = 0L;
        long todayRelease = 0L;
        long running = 0L;
        long pending = 0L;
        long todayFailed = 0L;
        for (DashboardStatRow row : stats) {
            boolean build = SOURCE_BUILD.equals(row.source());
            if (build) {
                todayBuild += row.todayCount();
            } else {
                todayRelease += row.todayCount();
            }
            if (STATUS_RUNNING.equals(row.status())) {
                running += row.totalCount();
            } else if (STATUS_PENDING.equals(row.status())) {
                pending += row.totalCount();
            }
            if (STATUS_FAILED.equals(row.status()) || STATUS_TIMEOUT.equals(row.status())) {
                todayFailed += row.todayCount();
            }
        }

        // 逻辑删除由 BaseModel 的 @TableLogic 自动过滤,这里只限定启用状态。
        Long enabledHostCount = hostMapper.selectCount(Wrappers.<Host>lambdaQuery().eq(Host::getStatus, 1));
        DashboardOverviewResponse.Metrics metrics = new DashboardOverviewResponse.Metrics(
                todayBuild, todayRelease, running, pending, todayFailed,
                enabledHostCount == null ? 0L : enabledHostCount);

        int safePageSize = Math.max(1, Math.min(pageSize, MAX_PAGE_SIZE));
        long taskTotal = dashboardMapper.countRecentTasks(onlyFailed);
        // 并发删除或筛选切换可能让页码越过末页,收敛后返回实际页码给前端同步高亮。
        long maxPageNo = Math.max(1L, (taskTotal + safePageSize - 1) / safePageSize);
        int safePageNo = (int) Math.max(1L, Math.min(Math.max(1, pageNo), maxPageNo));
        List<DashboardRecentTask> tasks = dashboardMapper.selectRecentTasks(
                (safePageNo - 1) * safePageSize, safePageSize, onlyFailed);

        List<DashboardApplicationVersion> applications = dashboardMapper.selectApplicationVersions();
        DashboardTrendStats trend = buildTrend(today);

        return new DashboardOverviewResponse(metrics, applications, trend, tasks, taskTotal, safePageNo, safePageSize);
    }

    /**
     * 组装近 7 天趋势:数据库只返回有数据的日期,其余日期补零保证前端横轴连续。
     *
     * @param today 服务端当天日期
     * @return 趋势与成功率
     */
    private DashboardTrendStats buildTrend(LocalDate today) {
        LocalDate start = today.minusDays(TREND_DAYS - 1L);
        List<DashboardTrendRow> rows = dashboardMapper.selectTrendStats(
                start.atStartOfDay(), today.plusDays(1L).atStartOfDay());

        Map<LocalDate, DashboardTrendRow> byDate = new LinkedHashMap<>();
        for (DashboardTrendRow row : rows) {
            byDate.put(row.statDate(), row);
        }

        List<DashboardTrendDay> days = new ArrayList<>(TREND_DAYS);
        for (int i = 0; i < TREND_DAYS; i++) {
            LocalDate date = start.plusDays(i);
            DashboardTrendRow row = byDate.get(date);
            if (row == null) {
                days.add(new DashboardTrendDay(date, 0L, 0L));
            } else {
                days.add(new DashboardTrendDay(date, row.buildCount(), row.releaseCount()));
            }
        }

        long finished = 0L;
        long success = 0L;
        for (DashboardTrendRow row : rows) {
            finished += row.finishedCount();
            success += row.successCount();
        }
        Integer successRate = finished == 0L ? null : (int) Math.round(success * 100.0 / finished);
        return new DashboardTrendStats(days, successRate, finished, success);
    }
}
