package com.laosuye.verflow.modules.dashboard.dto;

import java.time.LocalDateTime;

/**
 * 应用在各环境的最近成功发布版本,一行代表一个应用与环境的实际部署组合。
 *
 * @param applicationId 应用主键
 * @param applicationName 应用名称快照
 * @param environmentId 环境主键
 * @param environmentName 环境名称
 * @param versionNo 该组合最近一次成功发布的版本号
 * @param lastReleaseTime 该组合最近一次成功发布时间
 * @param behindLatest 同一应用是否已有更新的成功发布到其他环境
 * @author laosuye
 */
public record DashboardApplicationVersion(
        Long applicationId,
        String applicationName,
        Long environmentId,
        String environmentName,
        String versionNo,
        LocalDateTime lastReleaseTime,
        boolean behindLatest) {
}
