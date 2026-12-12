-- 定时任务启用开关：停用的任务不参与到期扫描，启用状态可随时切换。
-- 执行后需重启后端服务，使实体新增字段生效。

ALTER TABLE scheduled_task
    ADD COLUMN enabled TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用：1启用，0停用' AFTER status,
    ADD INDEX idx_scheduled_task_enabled (enabled, status, next_fire_time);
