-- 作者：laosuye
-- 用途：创建打包任务与构建制品表，保存不可变构建快照、执行状态和制品校验信息。
-- 前置条件：已执行 V1.0.0 至 V1.0.5 脚本，且 MySQL 版本为 8.0。
-- 影响范围：新增 build_task、build_artifact 两张业务表；不写入任务或制品数据。
-- 回滚方式：确认不存在需保留的打包记录和制品后，先 DROP TABLE build_artifact，再 DROP TABLE build_task。

CREATE TABLE IF NOT EXISTS build_task (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    task_no VARCHAR(64) NOT NULL COMMENT '任务号，逻辑未删除范围内唯一',
    build_config_id BIGINT NOT NULL COMMENT '发起时构建配置主键，仅用于关联查询',
    application_id BIGINT NOT NULL COMMENT '应用主键快照索引字段',
    environment_id BIGINT NOT NULL COMMENT '环境主键快照索引字段',
    application_name VARCHAR(128) NOT NULL COMMENT '应用名称快照',
    environment_name VARCHAR(128) NOT NULL COMMENT '环境名称快照',
    repository_url VARCHAR(512) NOT NULL COMMENT '仓库地址快照，不含凭证',
    git_credential_id BIGINT NULL COMMENT 'Git 凭证主键快照，不保存凭证明文',
    branch_name VARCHAR(128) NOT NULL COMMENT '本次构建分支',
    commit_id VARCHAR(64) NULL COMMENT '实际拉取的完整提交 SHA',
    commit_message VARCHAR(500) NULL COMMENT '实际提交说明',
    config_snapshot_json JSON NOT NULL COMMENT '脱敏构建配置、步骤与制品规则快照',
    status VARCHAR(16) NOT NULL COMMENT '任务状态：待排队、执行中、成功、失败、已取消、超时',
    failure_reason VARCHAR(500) NULL COMMENT '列表展示失败原因，不含敏感数据',
    workspace_path VARCHAR(512) NULL COMMENT '平台受控任务工作目录相对路径',
    log_file_path VARCHAR(512) NULL COMMENT '平台受控日志相对路径',
    start_time DATETIME NULL COMMENT '实际开始时间',
    end_time DATETIME NULL COMMENT '实际结束时间',
    duration_seconds INT NULL COMMENT '执行耗时秒数',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_build_task_no_delete (task_no, delete_flag) COMMENT '任务号与逻辑删除唯一索引',
    KEY idx_build_task_app_status_create (application_id, status, create_time, delete_flag) COMMENT '应用任务状态列表索引',
    KEY idx_build_task_config_create (build_config_id, create_time, delete_flag) COMMENT '构建配置历史查询索引',
    KEY idx_build_task_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='打包任务及不可变构建快照表';

CREATE TABLE IF NOT EXISTS build_artifact (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    build_task_id BIGINT NOT NULL COMMENT '所属成功打包任务主键',
    application_id BIGINT NOT NULL COMMENT '所属应用主键',
    artifact_name VARCHAR(255) NOT NULL COMMENT '制品下载文件名',
    artifact_type VARCHAR(16) NOT NULL COMMENT '制品类型：ZIP、JAR、WAR',
    storage_path VARCHAR(512) NOT NULL COMMENT '相对构建根目录的受控制品路径',
    file_size BIGINT NOT NULL COMMENT '文件大小，单位字节',
    sha256 VARCHAR(64) NOT NULL COMMENT '文件 SHA-256 完整性校验值',
    status VARCHAR(16) NOT NULL COMMENT '制品状态：AVAILABLE、DELETED',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    KEY idx_build_artifact_task_delete (build_task_id, delete_flag) COMMENT '任务制品查询索引',
    KEY idx_build_artifact_application_delete (application_id, delete_flag) COMMENT '应用制品查询索引',
    KEY idx_build_artifact_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='构建制品归档表';
