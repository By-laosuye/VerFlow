package com.laosuye.verflow.modules.database.dto;

import java.time.LocalDateTime;

/**
 * 数据库配置接口返回数据，密码字段永不返回。
 *
 * @param id 配置主键
 * @param configName 配置名称
 * @param databaseType 数据库类型
 * @param databaseTypeLabel 数据库类型显示名
 * @param host 数据库 IP 或主机名
 * @param port 数据库端口
 * @param jdbcUrl 系统拼接的 JDBC 连接串
 * @param databaseName 数据库名
 * @param username 数据库用户名
 * @param driverClass 自动匹配的 JDBC 驱动类名
 * @param status 配置状态
 * @param description 配置说明
 * @param createTime 创建时间
 * @author laosuye
 */
public record DatabaseConfigResponse(
        Long id,
        String configName,
        String databaseType,
        String databaseTypeLabel,
        String host,
        Integer port,
        String jdbcUrl,
        String databaseName,
        String username,
        String driverClass,
        Integer status,
        String description,
        LocalDateTime createTime) {
}
