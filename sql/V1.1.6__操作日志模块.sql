-- 作者：laosuye
-- 用途：新增操作日志表，持久化用户与系统自动动作产生的业务操作流水，支持按时间、操作人、模块与目标对象追责。
-- 前置条件：已执行 V1.0.0 至 V1.1.5 脚本，且 MySQL 版本为 8.0。
-- 影响范围：新增 sys_operation_log 一张业务表；不写入任何日志数据，也不改动任何现有业务表。
-- 回滚方式：确认无需保留操作日志后，直接 DROP TABLE sys_operation_log。

CREATE TABLE IF NOT EXISTS sys_operation_log (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    operation_time DATETIME NOT NULL COMMENT '操作发生时间',
    operator_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '操作人用户主键：0-系统自动动作',
    operator_name VARCHAR(64) NOT NULL COMMENT '操作人显示名快照，用户改名或删除后仍可追溯当时是谁',
    module VARCHAR(32) NOT NULL COMMENT '业务模块：发布管理/数据库管理/用户管理/配置管理/任务管理/安全认证',
    operation_type VARCHAR(16) NOT NULL COMMENT '动作类型：CREATE/UPDATE/DELETE/EXECUTE/CANCEL/ROLLBACK/STATUS/RESET/SYNC/UPLOAD/LOGIN/LOGOUT/SYSTEM',
    operation_desc VARCHAR(128) NOT NULL COMMENT '动作描述，如新建发布申请、执行数据库脚本',
    target_type VARCHAR(64) NULL COMMENT '目标对象类型，如 ReleaseApplication/DatabaseConfig',
    target_id VARCHAR(128) NULL COMMENT '目标主键，批量操作存逗号分隔的 ID 串',
    target_name VARCHAR(255) NULL COMMENT '目标名称快照，如配置名、应用名、发布单号',
    detail TEXT NULL COMMENT '脱敏后的操作摘要 JSON 或文本，单条最长 4000 字符',
    request_uri VARCHAR(255) NULL COMMENT '接口路径',
    request_method VARCHAR(8) NULL COMMENT 'HTTP 方法',
    ip VARCHAR(64) NULL COMMENT '来源 IP',
    trace_id VARCHAR(64) NULL COMMENT '与 RequestLogFilter 访问日志关联的追踪标识',
    status VARCHAR(16) NOT NULL COMMENT '操作结果：SUCCESS/FAIL',
    error_message VARCHAR(500) NULL COMMENT '失败原因，已脱敏且不含堆栈、连接串或密码',
    duration_ms BIGINT NULL COMMENT '业务方法耗时，单位毫秒',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除；审计日志恒为 0',
    PRIMARY KEY (id),
    KEY idx_operation_log_time (operation_time) COMMENT '按操作时间倒序分页索引',
    KEY idx_operation_log_operator (operator_user_id, operation_time) COMMENT '按操作人查询索引',
    KEY idx_operation_log_target (target_type, target_id) COMMENT '按目标对象查询完整生命周期索引',
    KEY idx_operation_log_module (module, operation_time) COMMENT '按业务模块筛选索引',
    KEY idx_operation_log_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='操作日志表：记录用户与系统自动动作产生的业务操作流水';
