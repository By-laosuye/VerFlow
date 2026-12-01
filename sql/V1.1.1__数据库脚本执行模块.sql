-- 作者：laosuye
-- 用途：创建数据库脚本执行模块，支持数据库配置、脚本管理与执行历史。
-- 前置条件：已执行 V1.0.0 ~ V1.1.0 初始化脚本。
-- 影响范围：新增 database_config、db_script、db_script_execution 三张表；不修改任何既有业务表。
-- 回滚方式：确认无配置与脚本数据后，依次 DROP TABLE db_script_execution、db_script、database_config。

CREATE TABLE IF NOT EXISTS database_config (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    config_name VARCHAR(64) NOT NULL COMMENT '数据库配置名称，逻辑未删除记录内唯一',
    database_type VARCHAR(16) NOT NULL DEFAULT 'MYSQL' COMMENT '数据库类型，决定驱动与 JDBC 串拼接规则',
    host VARCHAR(255) NOT NULL COMMENT '数据库 IP 或主机名',
    port INT NOT NULL DEFAULT 3306 COMMENT '数据库端口',
    jdbc_url VARCHAR(512) NOT NULL COMMENT '系统按类型+主机+端口+库名自动拼接的 JDBC 串',
    database_name VARCHAR(64) NOT NULL COMMENT '数据库名',
    username VARCHAR(64) NOT NULL COMMENT '数据库用户名',
    password_cipher VARCHAR(512) NOT NULL COMMENT '加密后的数据库密码及初始化向量',
    driver_class VARCHAR(128) NOT NULL COMMENT '按数据库类型自动匹配的 JDBC 驱动类名',
    status TINYINT NOT NULL DEFAULT 1 COMMENT '配置状态：1-启用，0-禁用',
    description VARCHAR(255) NULL COMMENT '配置说明',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_database_config_name_delete (config_name, delete_flag)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='数据库配置表';

CREATE TABLE IF NOT EXISTS db_script (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    script_name VARCHAR(128) NOT NULL COMMENT '脚本名称',
    script_version VARCHAR(32) NOT NULL COMMENT '脚本版本号，决定执行顺序',
    database_config_id BIGINT NOT NULL COMMENT '关联数据库配置主键',
    provider VARCHAR(64) NULL COMMENT '脚本提供人',
    sql_content LONGTEXT NOT NULL COMMENT 'SQL 内容',
    checksum CHAR(64) NOT NULL COMMENT 'SQL 内容 SHA-256，防止同版本脚本被改动',
    status VARCHAR(16) NOT NULL DEFAULT '待执行' COMMENT '脚本状态：待执行、执行中、已执行、失败、禁用',
    execution_count INT NOT NULL DEFAULT 0 COMMENT '累计执行次数',
    last_execution_id BIGINT NULL COMMENT '最近一次执行记录主键',
    description VARCHAR(255) NULL COMMENT '脚本说明',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_db_script_version (database_config_id, script_version, delete_flag),
    KEY idx_db_script_status (database_config_id, status, delete_flag),
    KEY idx_db_script_database (database_config_id, delete_flag)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='数据库脚本表';

CREATE TABLE IF NOT EXISTS db_script_execution (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    script_id BIGINT NOT NULL COMMENT '脚本主键',
    database_config_id BIGINT NOT NULL COMMENT '执行时关联的数据库配置主键',
    execution_no VARCHAR(64) NOT NULL COMMENT '执行编号：手动执行为 MAN- 开头，发布触发时使用发布执行编号',
    trigger_type VARCHAR(16) NOT NULL COMMENT '触发方式：MANUAL、RELEASE',
    release_application_id BIGINT NULL COMMENT '发布触发时关联的发布申请主键',
    status VARCHAR(16) NOT NULL COMMENT '执行状态：执行中、成功、失败',
    started_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '开始时间',
    end_time DATETIME NULL COMMENT '结束时间',
    duration_ms BIGINT NULL COMMENT '执行耗时，单位毫秒',
    executed_by BIGINT NOT NULL DEFAULT 0 COMMENT '执行人用户主键：0-系统用户',
    result_message VARCHAR(500) NULL COMMENT '执行结果摘要，失败原因脱敏',
    log_content LONGTEXT NULL COMMENT '执行日志正文，脱敏后随记录一并存储',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    KEY idx_db_script_execution_script (script_id, create_time),
    KEY idx_db_script_execution_database (database_config_id, create_time),
    KEY idx_db_script_execution_no (execution_no)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='数据库脚本执行记录表';
