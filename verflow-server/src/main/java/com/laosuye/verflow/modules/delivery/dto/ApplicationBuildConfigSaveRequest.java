package com.laosuye.verflow.modules.delivery.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * 应用代码来源与单条环境打包配置的聚合保存请求。
 *
 * @param sourceConfig 当前所选应用的代码来源
 * @param buildConfig 当前环境的打包配置
 * @author laosuye
 */
public record ApplicationBuildConfigSaveRequest(
        @NotNull(message = "代码来源配置不能为空") @Valid ApplicationSourceConfigRequest sourceConfig,
        @NotNull(message = "打包配置不能为空") @Valid BuildConfigRequest buildConfig) {
}
