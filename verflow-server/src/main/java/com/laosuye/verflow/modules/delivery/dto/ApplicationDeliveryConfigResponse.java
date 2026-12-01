package com.laosuye.verflow.modules.delivery.dto;

/**
 * 应用交付配置聚合保存结果。
 *
 * @param sourceConfig 已保存的代码来源配置
 * @param buildConfig 已保存的构建配置
 * @author laosuye
 */
public record ApplicationDeliveryConfigResponse(
        ApplicationSourceConfigResponse sourceConfig,
        BuildConfigResponse buildConfig) {
}
