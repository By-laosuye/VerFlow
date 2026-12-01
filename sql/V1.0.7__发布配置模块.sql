-- 作者：laosuye
-- 用途：创建发布配置、类型化参数及目标主机关联表，为后续受控制品发布与回滚提供配置来源。
-- 前置条件：已执行 V1.0.0 至 V1.0.6 脚本，且 MySQL 版本为 8.0。
-- 影响范围：新增 deployment_config、deployment_config_variable、deployment_config_host 三张业务表；不写入业务数据。
-- 回滚方式：确认不存在引用发布配置的发布或回滚任务后，先 DROP TABLE deployment_config_host、deployment_config_variable，再 DROP TABLE deployment_config。

CREATE TABLE IF NOT EXISTS deployment_config (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    config_name VARCHAR(128) NOT NULL COMMENT '发布配置名称',
    application_id BIGINT NOT NULL COMMENT '所属应用主键',
    environment_id BIGINT NOT NULL COMMENT '目标环境主键',
    host_group_id BIGINT NOT NULL COMMENT '目标主机组主键',
    deployment_mode VARCHAR(16) NOT NULL COMMENT '发布方式：SERIAL-串行，PARALLEL-有限并行',
    max_parallelism INT NOT NULL DEFAULT 1 COMMENT '最大并行主机数，串行方式固定为1',
    status TINYINT NOT NULL DEFAULT 1 COMMENT '状态：1-启用，0-停用',
    remark VARCHAR(500) NULL COMMENT '发布配置备注',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    KEY idx_deployment_config_application_environment (application_id, environment_id, delete_flag) COMMENT '应用与环境发布配置查询索引',
    KEY idx_deployment_config_environment_status (environment_id, status, delete_flag) COMMENT '环境发布配置筛选索引',
    KEY idx_deployment_config_host_group (host_group_id, delete_flag) COMMENT '主机组引用查询索引',
    KEY idx_deployment_config_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='应用发布配置表';

CREATE TABLE IF NOT EXISTS deployment_config_variable (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    deployment_config_id BIGINT NOT NULL COMMENT '所属发布配置主键',
    variable_key VARCHAR(64) NOT NULL COMMENT '受控参数键',
    value_type VARCHAR(32) NOT NULL COMMENT '参数类型：PATH、NAME、PORT、URL_PATH、ENUM、INTEGER、BOOLEAN、STATUS_CODES',
    plain_value VARCHAR(1000) NULL COMMENT '非敏感参数值',
    encrypted_value TEXT NULL COMMENT '敏感参数加密值，本期不写入明文',
    value_iv VARCHAR(64) NULL COMMENT '敏感参数加密随机初始化向量',
    sort_order INT NOT NULL COMMENT '参数展示顺序',
    remark VARCHAR(255) NULL COMMENT '参数说明',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_deployment_config_variable_delete (deployment_config_id, variable_key, delete_flag) COMMENT '配置参数与逻辑删除唯一索引',
    KEY idx_deployment_config_variable_config_sort (deployment_config_id, sort_order, delete_flag) COMMENT '配置参数顺序查询索引',
    KEY idx_deployment_config_variable_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='应用发布配置受控参数表';

CREATE TABLE IF NOT EXISTS deployment_config_host (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    deployment_config_id BIGINT NOT NULL COMMENT '所属发布配置主键',
    host_id BIGINT NOT NULL COMMENT '目标主机主键',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_deployment_config_host_delete (deployment_config_id, host_id, delete_flag) COMMENT '发布配置主机与逻辑删除唯一索引',
    KEY idx_deployment_config_host_config (deployment_config_id, delete_flag) COMMENT '发布配置目标主机查询索引',
    KEY idx_deployment_config_host_host (host_id, delete_flag) COMMENT '主机被发布配置引用查询索引',
    KEY idx_deployment_config_host_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='发布配置目标主机关联表';
