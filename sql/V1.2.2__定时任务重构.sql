-- 作者:laosuye
-- 用途:定时任务模块 V3 重构。任务改为面向发布配置/打包配置/Cron 的周期规则,并新增统一执行日志表。
-- 前置条件:已执行 V1.2.1__定时任务模块.sql,scheduled_task 表存在。
-- 影响范围:为 scheduled_task 增加 5 个字段与 2 个索引,新增 scheduled_task_log 一张日志表;不删历史列,旧数据兼容。
-- 回滚方式:删除新增索引与列(DROP INDEX/DROP COLUMN),并 DROP TABLE scheduled_task_log;执行前确认无运行中的定时任务。

ALTER TABLE scheduled_task
    ADD COLUMN cron_expression VARCHAR(64) NULL COMMENT 'Cron 时间表达式,Spring 6 位格式:秒 分 时 日 月 周' AFTER scheduled_time,
    ADD COLUMN next_fire_time DATETIME NULL COMMENT '下次触发时间,由服务端根据 cron 计算;到期扫描的核心字段' AFTER cron_expression,
    ADD COLUMN last_fire_time DATETIME NULL COMMENT '最近一次实际触发时间' AFTER next_fire_time,
    ADD COLUMN scope_type VARCHAR(32) NULL COMMENT '任务范围类型:DEPLOYMENT_CONFIG-发布配置;通用任务可扩展' AFTER biz_id,
    ADD COLUMN scope_id BIGINT NULL COMMENT '任务范围主键,如发布配置主键' AFTER scope_type,
    ADD INDEX idx_scheduled_task_fire (status, next_fire_time, next_retry_time, delete_flag) COMMENT '周期触发扫描索引,按状态与下次触发时间取到期任务',
    ADD INDEX idx_scheduled_task_scope (scope_type, scope_id, delete_flag) COMMENT '任务范围反查索引,校验同一范围是否已有同类任务';

-- 定时任务执行日志表:每次触发都落一条,覆盖成功、重试、跳过、失败与未注册类型。
CREATE TABLE IF NOT EXISTS scheduled_task_log (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    task_id BIGINT NOT NULL COMMENT '定时任务主键,便于按任务查询执行历史',
    task_no VARCHAR(64) NOT NULL COMMENT '任务编号快照,任务删除后仍可追溯',
    task_type VARCHAR(32) NOT NULL COMMENT '任务类型编码快照',
    trigger_time DATETIME NOT NULL COMMENT '实际开始执行时间',
    target_summary VARCHAR(500) NULL COMMENT '执行对象摘要,如应用/环境/分支或发布配置与保留份数',
    result VARCHAR(16) NOT NULL COMMENT '执行结果:SUCCESS-成功,RETRY-可重试,SKIPPED-前置不满足跳过,FAILED-失败,UNREGISTERED-类型未注册',
    failure_reason VARCHAR(1000) NULL COMMENT '脱敏后的失败或跳过原因,成功时为空',
    duration_ms BIGINT NOT NULL DEFAULT 0 COMMENT '关键耗时:处理器执行耗时,单位毫秒,不含排队时间',
    detail_json TEXT NULL COMMENT '结构化执行明细 JSON,如发布执行编号、删除汇总、业务状态',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键:0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键:0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记:0-未删除,1-已删除',
    PRIMARY KEY (id),
    KEY idx_scheduled_task_log_task (task_id, trigger_time, delete_flag) COMMENT '按任务查询执行历史索引',
    KEY idx_scheduled_task_log_no (task_no, trigger_time, delete_flag) COMMENT '按任务编号追溯索引',
    KEY idx_scheduled_task_log_time (trigger_time, delete_flag) COMMENT '按触发时间查询索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='定时任务执行日志表';
