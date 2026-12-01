package com.laosuye.verflow.modules.dashboard.dto;

/**
 * 打包与发布任务的按状态统计行,用于服务端归集看板指标。
 *
 * @param source 任务来源:BUILD-打包,RELEASE-发布或回滚
 * @param status 统一任务状态
 * @param todayCount 今日该状态下任务数
 * @param totalCount 该状态下未删除任务总数
 * @author laosuye
 */
public record DashboardStatRow(String source, String status, long todayCount, long totalCount) {
}
