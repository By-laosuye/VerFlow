package com.laosuye.verflow.modules.database.enums;

import java.util.Locale;

/**
 * 数据库类型枚举，统一维护驱动类名、默认端口与 JDBC 串拼接规则。
 * 新增类型时只需在此扩展一处，前端下拉由接口动态返回。
 *
 * @author laosuye
 */
public enum DatabaseType {

    /** MySQL。 */
    MYSQL("MySQL", "com.mysql.cj.jdbc.Driver", 3306,
            "jdbc:mysql://%s:%d/%s?useUnicode=true&characterEncoding=utf8"
                    + "&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false"),
    /** MariaDB。 */
    MARIADB("MariaDB", "org.mariadb.jdbc.Driver", 3306,
            "jdbc:mariadb://%s:%d/%s?useUnicode=true&characterEncoding=utf8"
                    + "&serverTimezone=Asia/Shanghai&allowPublicKeyRetrieval=true&useSSL=false"),
    /** PostgreSQL。 */
    POSTGRESQL("PostgreSQL", "org.postgresql.Driver", 5432,
            "jdbc:postgresql://%s:%d/%s");

    private final String label;
    private final String driverClass;
    private final int defaultPort;
    private final String urlTemplate;

    DatabaseType(String label, String driverClass, int defaultPort, String urlTemplate) {
        this.label = label;
        this.driverClass = driverClass;
        this.defaultPort = defaultPort;
        this.urlTemplate = urlTemplate;
    }

    public String getLabel() {
        return label;
    }

    public String getDriverClass() {
        return driverClass;
    }

    public int getDefaultPort() {
        return defaultPort;
    }

    /**
     * 按类型、主机、端口、库名拼接 JDBC 串；端口为空或非正数时用类型默认端口。
     */
    public String buildJdbcUrl(String host, Integer port, String databaseName) {
        int safePort = port == null || port <= 0 ? defaultPort : port;
        return String.format(urlTemplate, host, safePort, databaseName);
    }

    /** 按请求值解析类型，兼容大小写；未知值返回 null。 */
    public static DatabaseType fromValue(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (DatabaseType type : values()) {
            if (type.name().equals(normalized)) return type;
        }
        return null;
    }
}
