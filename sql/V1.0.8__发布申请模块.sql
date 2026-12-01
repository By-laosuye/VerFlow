-- 作者:laosuye
-- 用途:创建发布申请与发布申请目标主机快照表,固化一次发布使用的发布配置、发布包和主机范围。
-- 前置条件:已执行 V1.0.0 至 V1.0.7 脚本,且 MySQL 版本为 8.0。
-- 影响范围:新增 release_application、release_application_host 两张业务表;不写入业务数据。
-- 回滚方式:确认不存在引用发布申请的发布执行任务后,先 DROP TABLE release_application_host,再 DROP TABLE release_application。

CREATE TABLE IF NOT EXISTS release_application (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    version_no VARCHAR(32) NOT NULL COMMENT '发布版本号,格式为 yyyyMMdd.V序号,同一天内递增',
    application_id BIGINT NOT NULL COMMENT '应用主键',
    application_name VARCHAR(128) NOT NULL COMMENT '应用名称快照',
    application_type VARCHAR(16) NOT NULL COMMENT '应用类型快照:ZIP-前端静态资源,JAR-Java 应用,WAR-Web 应用',
    environment_id BIGINT NOT NULL COMMENT '目标环境主键',
    environment_name VARCHAR(128) NOT NULL COMMENT '环境名称快照',
    deployment_config_id BIGINT NOT NULL COMMENT '发布配置主键,仅用于追溯,执行时以快照为准',
    deployment_config_snapshot_json TEXT NULL COMMENT '发布配置与受控参数脱敏快照,不含任何凭证或密钥明文',
    package_source_type VARCHAR(32) NOT NULL COMMENT '发布包来源:UPLOAD-上传新包,BUILD_ARTIFACT-打包产物,HISTORY-历史包,ONLINE_BUILD-在线打包',
    artifact_id BIGINT NULL COMMENT '引用的构建产物主键,仅打包产物来源写入',
    build_config_id BIGINT NULL COMMENT '在线打包使用的构建配置主键,仅在线打包来源写入',
    branch_name VARCHAR(255) NULL COMMENT '在线打包选择的 Git 分支,仅在线打包来源写入',
    commit_id VARCHAR(64) NULL COMMENT '在线打包最近一次提交号快照',
    commit_message VARCHAR(500) NULL COMMENT '在线打包最近一次提交说明快照',
    commit_author VARCHAR(128) NULL COMMENT '在线打包最近一次提交作者快照',
    commit_time DATETIME NULL COMMENT '在线打包最近一次提交时间快照',
    package_name VARCHAR(255) NULL COMMENT '发布包文件名快照,在线打包尚未生成产物时为空',
    package_path VARCHAR(512) NULL COMMENT '相对受控制品根目录的发布包存储路径',
    package_size BIGINT NOT NULL DEFAULT 0 COMMENT '发布包字节大小,在线打包尚未生成产物时为0',
    package_sha256 VARCHAR(64) NULL COMMENT '发布包 SHA-256 完整性校验值',
    status VARCHAR(16) NOT NULL DEFAULT '待排队' COMMENT '统一任务状态:待排队、执行中、成功、失败、已取消、超时',
    content VARCHAR(1000) NULL COMMENT '发布内容,描述本次功能、修复点或影响范围',
    description VARCHAR(1000) NULL COMMENT '发布说明,描述后续执行时的注意事项',
    rollback_description VARCHAR(1000) NULL COMMENT '回滚说明,记录回退包与人工操作步骤',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键:0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键:0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记:0-未删除,1-已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_release_application_version_delete (version_no, delete_flag) COMMENT '发布版本号唯一索引,防止同一天重复版本号',
    KEY idx_release_application_scope_status (application_id, environment_id, status, delete_flag) COMMENT '应用、环境与状态筛选索引',
    KEY idx_release_application_create_time (create_time, delete_flag) COMMENT '列表按申请时间倒序查询索引',
    KEY idx_release_application_deployment_config (deployment_config_id, delete_flag) COMMENT '发布配置引用查询索引',
    KEY idx_release_application_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='发布申请表';

CREATE TABLE IF NOT EXISTS release_application_host (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    release_application_id BIGINT NOT NULL COMMENT '所属发布申请主键',
    host_id BIGINT NOT NULL COMMENT '主机主键,仅用于追溯,执行时以主机快照为准',
    host_name VARCHAR(128) NOT NULL COMMENT '主机名称快照',
    host_address VARCHAR(128) NOT NULL COMMENT '主机地址快照',
    ssh_port INT NOT NULL COMMENT 'SSH 端口快照',
    host_snapshot_json TEXT NULL COMMENT '主机连接信息脱敏快照,不保存密码与私钥明文',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '发布顺序,决定串行或有限并行的调度次序',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键:0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键:0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记:0-未删除,1-已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_release_application_host_delete (release_application_id, host_id, delete_flag) COMMENT '同一申请内主机唯一索引',
    KEY idx_release_application_host_application (release_application_id, sort_order, delete_flag) COMMENT '按申请读取发布顺序索引',
    KEY idx_release_application_host_host (host_id, delete_flag) COMMENT '主机引用查询索引',
    KEY idx_release_application_host_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='发布申请目标主机快照表';