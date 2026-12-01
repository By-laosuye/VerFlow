package com.laosuye.verflow.modules.delivery.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/**
 * 应用交付配置聚合保存请求，同时维护代码来源和唯一构建规则。
 *
 * @param sourceConfig 代码来源配置
 * @param buildConfig 构建配置
 * @author laosuye
 */
public record ApplicationDeliveryConfigRequest(
        @NotNull(message = "代码来源配置不能为空") @Valid ApplicationSourceConfigRequest sourceConfig,
        @NotNull(message = "构建配置不能为空") @Valid BuildConfigRequest buildConfig) {
}
