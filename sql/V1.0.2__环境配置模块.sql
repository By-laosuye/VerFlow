-- 作者：laosuye
-- 用途：创建 VerFlow 环境配置模块的环境基础信息表，并初始化 dev、test、prod 环境。
-- 前置条件：已创建 MySQL 8 数据库 verflow，并已执行用户表和主机管理模块初始化脚本。
-- 影响范围：新增 environment 业务表及三条预置环境记录；不包含主机组绑定、变量、通知或凭证数据。
-- 回滚方式：确认无应用、发布任务等业务引用后，执行 DROP TABLE environment;

CREATE TABLE IF NOT EXISTS environment (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    environment_code VARCHAR(32) NOT NULL COMMENT '环境编码，逻辑未删除记录内唯一，创建后不可修改',
    environment_name VARCHAR(64) NOT NULL COMMENT '环境名称',
    spring_profile VARCHAR(96) NULL COMMENT '可选的 Spring Profile 启动参数，例如-Dspring.profiles.active=prod',
    status TINYINT NOT NULL DEFAULT 1 COMMENT '环境状态：1-启用，0-禁用',
    description VARCHAR(255) NULL COMMENT '环境说明',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    KEY idx_environment_code_delete (environment_code, delete_flag) COMMENT '环境编码与逻辑删除查询索引',
    KEY idx_environment_status_delete (status, delete_flag) COMMENT '环境状态与逻辑删除查询索引',
    KEY idx_environment_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='部署环境配置表';

-- 初始化预置环境；重复执行不修改已有配置，也不重复插入。
INSERT INTO environment (environment_code, environment_name, spring_profile, status, description)
SELECT 'dev', '开发环境', '-Dspring.profiles.active=dev', 1, '用于日常开发联调的环境'
WHERE NOT EXISTS (SELECT 1 FROM environment WHERE environment_code = 'dev' AND delete_flag = 0);

INSERT INTO environment (environment_code, environment_name, spring_profile, status, description)
SELECT 'test', '测试环境', '-Dspring.profiles.active=test', 1, '用于功能和集成测试的环境'
WHERE NOT EXISTS (SELECT 1 FROM environment WHERE environment_code = 'test' AND delete_flag = 0);

INSERT INTO environment (environment_code, environment_name, spring_profile, status, description)
SELECT 'prod', '生产环境', '-Dspring.profiles.active=prod', 1, '用于正式业务运行的环境'
WHERE NOT EXISTS (SELECT 1 FROM environment WHERE environment_code = 'prod' AND delete_flag = 0);
