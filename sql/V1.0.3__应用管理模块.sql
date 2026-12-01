-- 作者：laosuye
-- 用途：创建 VerFlow 应用管理模块的应用基础信息表。
-- 前置条件：已创建 MySQL 8 数据库 verflow，并已执行用户表初始化脚本。
-- 影响范围：新增 application 业务表，并维护供打包配置回填的默认 Git 仓库、产物路径和包文件名；不包含凭证、分支、变量、模板、打包或发布数据。
-- 回滚方式：确认无后续构建、制品和发布任务引用后，执行 DROP TABLE application;

CREATE TABLE IF NOT EXISTS application (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    application_code VARCHAR(64) NOT NULL COMMENT '应用编码，逻辑未删除记录内唯一，创建后不可修改',
    application_name VARCHAR(128) NOT NULL COMMENT '应用名称',
    application_type VARCHAR(16) NOT NULL COMMENT '应用类型：ZIP-前端静态资源压缩包，JAR-Java Jar 包，WAR-Java War 包',
    repository_url VARCHAR(512) NULL COMMENT '应用默认 Git 仓库地址，新增打包配置时回填，可由环境配置覆盖',
    artifact_source_path VARCHAR(512) NULL COMMENT '应用默认构建产物相对路径，新增打包配置时回填，可由环境配置覆盖',
    artifact_name_rule VARCHAR(255) NULL COMMENT '应用默认包文件名，新增打包配置时回填，可由环境配置覆盖',
    remark VARCHAR(500) NULL COMMENT '应用备注',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    KEY idx_application_code_delete (application_code, delete_flag) COMMENT '应用编码与逻辑删除查询索引',
    KEY idx_application_type_delete (application_type, delete_flag) COMMENT '应用类型与逻辑删除查询索引',
    KEY idx_application_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='业务应用基础信息表';
