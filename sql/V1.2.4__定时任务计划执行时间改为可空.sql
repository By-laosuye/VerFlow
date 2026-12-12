-- 作者:laosuye
-- 用途:修复创建定时任务保存报错 Field 'scheduled_time' doesn't have a default value。
-- 背景:V3 重构后定时任务改用 cron_expression + next_fire_time 调度,创建时不再写入 scheduled_time;
--       但 V1.2.1 建表时该列为 NOT NULL 且无默认值,导致 MyBatis-Plus insert 不带该列时 MySQL 报错。
-- 影响范围:仅将 scheduled_task.scheduled_time 由 NOT NULL 调整为 NULL,保留列供历史单次任务数据兼容;
--           不改变任何调度逻辑,不删数据。可重复执行。
-- 回滚:ALTER TABLE scheduled_task MODIFY COLUMN scheduled_time DATETIME NOT NULL COMMENT '计划执行时间,服务端本地时间';

ALTER TABLE scheduled_task
    MODIFY COLUMN scheduled_time DATETIME NULL COMMENT '计划执行时间,历史单次任务字段;V3 周期任务不使用,可为空';
