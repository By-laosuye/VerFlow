-- 作者：laosuye
-- 用途：创建 VerFlow 通用全局配置表，当前维护平台服务端本机的构建临时根目录，后续非敏感全局配置可复用此表。
-- 前置条件：已创建 MySQL 8 数据库 verflow，并已执行用户表初始化脚本。
-- 影响范围：新增 system_config 业务表；不写入配置数据，由管理员在全局配置页面维护。
-- 回滚方式：确认不存在依赖该配置的构建任务后，执行 DROP TABLE system_config;

CREATE TABLE IF NOT EXISTS system_config (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    config_key VARCHAR(128) NOT NULL COMMENT '全局配置键，例如 BUILD_WORKSPACE_ROOT',
    config_value TEXT NOT NULL COMMENT '非敏感全局配置值',
    description VARCHAR(500) NULL COMMENT '配置说明',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_system_config_key_delete (config_key, delete_flag) COMMENT '配置键与逻辑删除唯一查询索引',
    KEY idx_system_config_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='全局系统配置表';
