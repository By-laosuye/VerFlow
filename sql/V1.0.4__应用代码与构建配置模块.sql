-- 作者：laosuye
-- 用途：创建 VerFlow 应用代码来源、Git 凭证和受控构建配置相关业务表。
-- 前置条件：已创建 MySQL 8 数据库 verflow，且已执行用户表、环境配置和应用管理模块脚本。
-- 影响范围：新增 git_credential、application_source_config、build_config、build_config_step 四张业务表；不写入真实仓库地址、账号、密码或私钥。
-- 回滚方式：确认没有后续构建任务、制品或审计记录引用后，按依赖反序执行 DROP TABLE build_config_step; DROP TABLE build_config; DROP TABLE application_source_config; DROP TABLE git_credential;

CREATE TABLE IF NOT EXISTS git_credential (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    credential_name VARCHAR(64) NOT NULL COMMENT 'Git 凭证名称，逻辑未删除记录内唯一',
    credential_type VARCHAR(32) NOT NULL COMMENT 'Git 凭证类型：USERNAME_PASSWORD 或 SSH_PRIVATE_KEY',
    login_name VARCHAR(128) NOT NULL COMMENT 'Git 登录用户名，用户名密码和 SSH 私钥认证均必填',
    encrypted_secret TEXT NOT NULL COMMENT 'AES-GCM 加密后的 Git 密码或 SSH 私钥，不可返回前端',
    secret_iv VARCHAR(64) NOT NULL COMMENT 'Git 凭证加密随机初始化向量，不可返回前端',
    status TINYINT NOT NULL DEFAULT 1 COMMENT '凭证状态：1-启用，0-停用',
    remark VARCHAR(500) NULL COMMENT '凭证备注',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    KEY uk_git_credential_name_delete (credential_name, delete_flag) COMMENT 'Git 凭证名称与逻辑删除唯一查询索引',
    KEY idx_git_credential_status_delete (status, delete_flag) COMMENT 'Git 凭证状态查询索引',
    KEY idx_git_credential_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='Git 仓库认证凭证表';

CREATE TABLE IF NOT EXISTS application_source_config (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    application_id BIGINT NOT NULL COMMENT '所属应用主键，逻辑未删除记录内唯一',
    repository_url VARCHAR(512) NOT NULL COMMENT 'Git 仓库地址，仅允许受控 HTTP(S)、SSH 协议或 Git SSH 地址',
    git_credential_id BIGINT NULL COMMENT 'Git 凭证主键，公开仓库可为空',
    default_branch VARCHAR(128) NOT NULL COMMENT '默认 Git 分支名称',
    remark VARCHAR(500) NULL COMMENT '代码来源备注',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_application_source_application_delete (application_id, delete_flag) COMMENT '同一应用仅允许一份未删除代码来源配置',
    KEY idx_application_source_credential_delete (git_credential_id, delete_flag) COMMENT 'Git 凭证引用查询索引',
    KEY idx_application_source_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='应用 Git 代码来源配置表';

CREATE TABLE IF NOT EXISTS build_config (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    config_code VARCHAR(64) NOT NULL COMMENT '构建配置编码，创建后不可修改，逻辑未删除记录内唯一',
    config_name VARCHAR(128) NOT NULL COMMENT '构建配置名称',
    application_id BIGINT NOT NULL COMMENT '所属应用主键',
    environment_id BIGINT NOT NULL COMMENT '关联环境主键，同一应用同一环境仅允许一份启用或停用的构建配置',
    repository_url VARCHAR(512) NOT NULL COMMENT '本构建配置使用的 Git 仓库地址',
    git_credential_id BIGINT NULL COMMENT '本构建配置使用的 Git 凭证主键，公开仓库可为空',
    default_branch VARCHAR(128) NOT NULL COMMENT '本构建配置使用的 Git 分支名称',
    build_tool VARCHAR(16) NOT NULL COMMENT '构建工具：MAVEN、NPM、PNPM',
    artifact_source_path VARCHAR(512) NOT NULL COMMENT '相对 Git 工作目录的构建产物来源路径',
    artifact_packaging_mode VARCHAR(32) NOT NULL COMMENT '制品归档方式：FILE 或 DIRECTORY_TO_ZIP',
    artifact_name_rule VARCHAR(255) NOT NULL COMMENT '制品归档名称规则，仅允许有限占位符',
    timeout_seconds INT NOT NULL DEFAULT 600 COMMENT '整体构建超时时间，单位秒，默认10分钟',
    status TINYINT NOT NULL DEFAULT 1 COMMENT '构建配置状态：1-启用，0-停用',
    remark VARCHAR(500) NULL COMMENT '构建配置备注',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    KEY uk_build_config_code_delete (config_code, delete_flag) COMMENT '构建配置编码唯一查询索引',
    KEY idx_build_config_app_env_delete (application_id, environment_id, delete_flag) COMMENT '应用环境构建配置查询索引',
    KEY idx_build_config_credential_delete (git_credential_id, delete_flag) COMMENT 'Git 凭证引用查询索引',
    KEY idx_build_config_status_delete (status, delete_flag) COMMENT '构建配置状态查询索引',
    KEY idx_build_config_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='应用受控构建配置表';

CREATE TABLE IF NOT EXISTS build_config_step (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    build_config_id BIGINT NOT NULL COMMENT '所属构建配置主键',
    step_order INT NOT NULL COMMENT '构建步骤顺序，从1开始且同一构建配置内唯一',
    step_name VARCHAR(128) NOT NULL COMMENT '构建步骤名称',
    operation_type VARCHAR(32) NOT NULL COMMENT '受控操作类型：MAVEN_EXECUTE、NPM_INSTALL、NPM_RUN、PNPM_INSTALL、PNPM_RUN',
    arguments_json JSON NOT NULL COMMENT '受控工具参数 JSON 字符串数组，禁止保存 Shell 命令文本',
    working_directory VARCHAR(512) NULL COMMENT '相对 Git 工作目录的步骤执行目录，为空表示根目录',
    timeout_seconds INT NULL COMMENT '可选单步骤超时秒数，为空时继承构建配置超时',
    remark VARCHAR(500) NULL COMMENT '构建步骤备注',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    KEY uk_build_config_step_order_delete (build_config_id, step_order, delete_flag) COMMENT '构建配置步骤顺序唯一查询索引',
    KEY idx_build_config_step_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='应用受控构建步骤表';
