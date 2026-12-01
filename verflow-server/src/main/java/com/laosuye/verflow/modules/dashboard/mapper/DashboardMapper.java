package com.laosuye.verflow.modules.dashboard.mapper;

import com.laosuye.verflow.modules.dashboard.dto.DashboardApplicationVersion;
import com.laosuye.verflow.modules.dashboard.dto.DashboardRecentTask;
import com.laosuye.verflow.modules.dashboard.dto.DashboardStatRow;
import com.laosuye.verflow.modules.dashboard.dto.DashboardTrendRow;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/**
 * 首页看板数据访问接口,所有统计与合并查询都在 XML 中维护,不涉及单表写入。
 *
 * @author laosuye
 */
public interface DashboardMapper {

    /**
     * 按任务来源与状态统计打包和发布记录,区分今日新增与全部未删除数量。
     *
     * @param todayStart 今日零点,由服务端生成避免数据库时区差异
     * @return 统计行集合
     */
    List<DashboardStatRow> selectStatusStats(@Param("todayStart") LocalDateTime todayStart);

    /**
     * 查询两类任务合并后的指定页记录。
     *
     * @param offset 起始行,由页码与每页条数计算
     * @param limit 返回条数上限
     * @param onlyFailed 是否只取失败或超时任务
     * @return 按创建时间倒序的任务列表
     */
    List<DashboardRecentTask> selectRecentTasks(@Param("offset") int offset,
            @Param("limit") int limit, @Param("onlyFailed") boolean onlyFailed);

    /**
     * 统计符合筛选条件的任务总数,供看板分页。
     *
     * @param onlyFailed 是否只统计失败或超时任务
     * @return 任务总数
     */
    long countRecentTasks(@Param("onlyFailed") boolean onlyFailed);

    /**
     * 查询各应用在启用环境上最近一次成功发布的版本,一行代表一个应用与环境的部署组合。
     *
     * @return 按应用主键、环境主键升序的版本列表
     */
    List<DashboardApplicationVersion> selectApplicationVersions();

    /**
     * 按日聚合近 7 天的打包、发布数量与发布成功率分子分母。
     *
     * @param startTime 起始时间,含当日零点
     * @param endTime 结束时间,不含次日零点
     * @return 有数据的日期聚合行,无数据日期由服务层补齐
     */
    List<DashboardTrendRow> selectTrendStats(@Param("startTime") LocalDateTime startTime,
            @Param("endTime") LocalDateTime endTime);
}
