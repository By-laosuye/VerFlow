package com.laosuye.verflow.modules.environment.dto;

/**
 * 环境列表与详情返回数据。
 *
 * @param id 主键
 * @param environmentCode 环境编码
 * @param environmentName 环境名称
 * @param springProfile 可选的 Spring Profile 启动参数
 * @param status 环境状态
 * @param description 环境说明
 * @author laosuye
 */
public record EnvironmentResponse(
        Long id,
        String environmentCode,
        String environmentName,
        String springProfile,
        Integer status,
        String description) {
}
