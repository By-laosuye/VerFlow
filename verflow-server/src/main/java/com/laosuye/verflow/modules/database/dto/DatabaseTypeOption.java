package com.laosuye.verflow.modules.database.dto;

/**
 * 数据库类型下拉选项，供前端选择类型后自动带出默认端口与驱动。
 *
 * @param value 类型值，如 MYSQL
 * @param label 显示名，如 MySQL
 * @param defaultPort 默认端口
 * @param driverClass 自动匹配的驱动类名
 * @author laosuye
 */
public record DatabaseTypeOption(
        String value,
        String label,
        int defaultPort,
        String driverClass) {
}
