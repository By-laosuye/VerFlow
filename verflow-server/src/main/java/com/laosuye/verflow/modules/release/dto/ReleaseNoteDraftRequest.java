package com.laosuye.verflow.modules.release.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 生成发布说明草稿请求。
 * 只读操作，不落库；应用与环境名称仅用于组织说明文本，服务端仍以构建配置为准校验仓库。
 *
 * @param buildConfigId 在线打包使用的构建配置主键
 * @param branchName 分支名称
 * @param applicationName 应用名称，可为空
 * @param environmentName 环境名称，可为空
 * @param hostCount 本次计划发布的主机数量，可为空
 * @author laosuye
 */
public record ReleaseNoteDraftRequest(
        @NotNull(message = "请选择在线打包使用的构建配置")
        Long buildConfigId,
        @NotBlank(message = "请选择分支")
        @Size(max = 255, message = "分支名称不能超过255个字符")
        String branchName,
        @Size(max = 200, message = "应用名称不能超过200个字符")
        String applicationName,
        @Size(max = 200, message = "环境名称不能超过200个字符")
        String environmentName,
        @Min(value = 0, message = "发布主机数量不合法")
        @Max(value = 200, message = "发布主机数量不合法")
        Integer hostCount) {
}
