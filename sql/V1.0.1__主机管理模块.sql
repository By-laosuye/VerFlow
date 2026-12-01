-- 作者：laosuye
-- 用途：创建 VerFlow 主机管理模块的主机分组与主机配置表。
-- 前置条件：已创建 MySQL 8 数据库 verflow，并已执行用户表初始化脚本。
-- 影响范围：新增 host_group、host 两张业务表及默认主机分组；不写入任何主机、密码或私钥。
-- 回滚方式：确认无业务引用后，依次执行 DROP TABLE host; DROP TABLE host_group;

CREATE TABLE IF NOT EXISTS host_group (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    group_name VARCHAR(64) NOT NULL COMMENT '主机分组名称，逻辑未删除记录内唯一',
    description VARCHAR(255) NULL COMMENT '主机分组说明',
    is_default TINYINT NOT NULL DEFAULT 0 COMMENT '是否默认分组：1-是，0-否',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    KEY idx_host_group_name_delete (group_name, delete_flag) COMMENT '主机分组名称与逻辑删除查询索引',
    KEY idx_host_group_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='主机分组表';

CREATE TABLE IF NOT EXISTS host (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    host_name VARCHAR(64) NOT NULL COMMENT '主机名称，逻辑未删除记录内唯一',
    host_group_id BIGINT NOT NULL COMMENT '所属主机分组主键',
    host_address VARCHAR(255) NOT NULL COMMENT '主机 IP 地址或合法主机名',
    ssh_port INT NOT NULL DEFAULT 22 COMMENT 'SSH 连接端口，范围1至65535',
    login_user VARCHAR(64) NOT NULL COMMENT 'SSH 登录用户名',
    login_type VARCHAR(32) NOT NULL COMMENT '登录方式：PASSWORD-密码登录，PRIVATE_KEY-私钥登录',
    encrypted_login_secret TEXT NOT NULL COMMENT 'AES-GCM 加密后的密码或私钥内容',
    login_secret_iv VARCHAR(64) NOT NULL COMMENT '密码或私钥加密随机初始化向量',
    temp_directory VARCHAR(512) NOT NULL DEFAULT '/tmp' COMMENT '目标主机上传临时目录',
    remark VARCHAR(500) NULL COMMENT '主机备注',
    status TINYINT NOT NULL DEFAULT 1 COMMENT '主机状态：1-启用，0-禁用',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    KEY idx_host_name_delete (host_name, delete_flag) COMMENT '主机名称与逻辑删除查询索引',
    KEY idx_host_group_delete_flag (host_group_id, delete_flag) COMMENT '按主机分组查询主机索引',
    KEY idx_host_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='目标主机配置表';

-- 初始化默认主机分组；重复执行不修改已有记录。
INSERT INTO host_group (group_name, description, is_default)
VALUES ('默认分组', '系统初始化默认主机分组', 1)
ON DUPLICATE KEY UPDATE id = id;
