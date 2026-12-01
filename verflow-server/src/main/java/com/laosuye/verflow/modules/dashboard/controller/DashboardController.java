package com.laosuye.verflow.modules.dashboard.controller;

import com.laosuye.verflow.common.api.ApiResponse;
import com.laosuye.verflow.modules.dashboard.dto.DashboardOverviewResponse;
import com.laosuye.verflow.modules.dashboard.service.DashboardService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 首页看板接口,提供聚合统计与分页的任务动态数据。
 *
 * @author laosuye
 */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    /** 看板业务服务。 */
    @Autowired
    private DashboardService dashboardService;

    /**
     * 查询首页看板数据,不暴露任何主机凭证与敏感配置。
     *
     * @param pageNo 页码,从 1 开始
     * @param pageSize 每页条数,上限 100
     * @param onlyFailed 是否只看失败或超时任务
     * @return 指标与当前页任务
     */
    @GetMapping("/overview")
    public ApiResponse<DashboardOverviewResponse> overview(
            @RequestParam(defaultValue = "1") int pageNo,
            @RequestParam(defaultValue = "10") int pageSize,
            @RequestParam(defaultValue = "false") boolean onlyFailed) {
        return ApiResponse.success(dashboardService.overview(pageNo, pageSize, onlyFailed));
    }
}
