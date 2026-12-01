-- 作者：laosuye
-- 用途：初始化 VerFlow 本地密码登录用户表，并创建默认管理员账号。
-- 前置条件：已创建 MySQL 8 数据库 verflow，当前连接账号具备建表和写入权限。
-- 影响范围：仅创建 sys_user 表；表包含统一审计字段和逻辑删除标记；首次执行插入 admin 账号，重复执行不会覆盖既有密码。
-- 回滚方式：确认无业务数据后执行 DROP TABLE sys_user;

CREATE TABLE IF NOT EXISTS sys_user (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    username VARCHAR(64) NOT NULL COMMENT '登录账号，系统内唯一',
    password_hash VARCHAR(100) NOT NULL COMMENT 'BCrypt 密码哈希值，禁止保存明文密码',
    display_name VARCHAR(64) NOT NULL COMMENT '用户显示名称',
    role_code VARCHAR(32) NOT NULL DEFAULT 'ADMIN' COMMENT '角色编码，预留后续角色权限扩展',
    status TINYINT NOT NULL DEFAULT 1 COMMENT '账号状态：1-启用，0-禁用',
    last_login_at DATETIME NULL COMMENT '最近一次登录成功时间',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_sys_user_username (username) COMMENT '登录账号唯一索引',
    KEY idx_sys_user_status (status) COMMENT '账号状态查询索引',
    KEY idx_sys_user_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='系统用户表';

-- 默认管理员：admin；初始密码 123456 的 BCrypt 哈希。
-- 已存在 admin 账号时不更新密码，避免重复执行脚本导致密码被重置。
INSERT INTO sys_user (username, password_hash, display_name, role_code, status)
VALUES ('admin', '$2b$10$GUR3Zel3QlCYCQolK76ZGOXvv.fK9RpQfPthcRwffz6vpymARyCGS', '系统管理员', 'ADMIN', 1)
ON DUPLICATE KEY UPDATE id = id;
