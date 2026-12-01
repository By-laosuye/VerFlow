-- 作者:laosuye
-- 用途:为发布申请及其目标主机增加发布执行状态、步骤进度与受控日志位置。
-- 前置条件:已执行 V1.0.0 至 V1.0.8 脚本，MySQL 版本为 8.0。
-- 影响范围:扩展 release_application、release_application_host；不写入或删除业务数据。
-- 回滚方式:确认不存在依赖执行信息的发布记录后，删除本脚本新增字段和索引；日志文件需在服务器受控目录中单独清理。

ALTER TABLE release_application
    ADD COLUMN execution_no VARCHAR(40) NULL COMMENT '发布执行编号,全局唯一,执行开始后生成' AFTER status,
    ADD COLUMN build_task_id BIGINT NULL COMMENT '在线打包来源生成的构建任务主键' AFTER execution_no,
    ADD COLUMN current_step VARCHAR(32) NULL COMMENT '当前发布全局步骤编码' AFTER build_task_id,
    ADD COLUMN start_time DATETIME NULL COMMENT '发布实际开始执行时间' AFTER current_step,
    ADD COLUMN end_time DATETIME NULL COMMENT '发布实际结束执行时间' AFTER start_time,
    ADD COLUMN duration_seconds INT NULL COMMENT '发布执行耗时,单位秒' AFTER end_time,
    ADD COLUMN failure_reason VARCHAR(500) NULL COMMENT '发布失败或超时的脱敏摘要' AFTER duration_seconds,
    ADD COLUMN log_file_path VARCHAR(512) NULL COMMENT '相对发布任务受控根目录的日志文件路径' AFTER failure_reason,
    ADD UNIQUE KEY uk_release_application_execution_delete (execution_no, delete_flag) COMMENT '发布执行编号唯一索引',
    ADD KEY idx_release_application_status_create (status, create_time, delete_flag) COMMENT '执行状态与创建时间查询索引';

ALTER TABLE release_application_host
    ADD COLUMN status VARCHAR(16) NOT NULL DEFAULT '待排队' COMMENT '主机发布状态:待排队、执行中、成功、失败、已取消、超时' AFTER sort_order,
    ADD COLUMN current_step VARCHAR(32) NULL COMMENT '当前或最后执行的主机步骤编码' AFTER status,
    ADD COLUMN start_time DATETIME NULL COMMENT '主机实际开始执行时间' AFTER current_step,
    ADD COLUMN end_time DATETIME NULL COMMENT '主机实际结束执行时间' AFTER start_time,
    ADD COLUMN duration_seconds INT NULL COMMENT '主机执行耗时,单位秒' AFTER end_time,
    ADD COLUMN failure_reason VARCHAR(500) NULL COMMENT '主机失败或超时的脱敏摘要' AFTER duration_seconds,
    ADD COLUMN backup_path VARCHAR(512) NULL COMMENT '相对目标主机受控部署根目录的备份路径' AFTER failure_reason,
    ADD KEY idx_release_application_host_status (release_application_id, status, delete_flag) COMMENT '按发布申请查询主机执行状态索引';
