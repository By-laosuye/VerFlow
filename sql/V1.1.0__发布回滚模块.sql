-- 作者:laosuye
-- 用途:为发布申请增加任务类型与回滚来源,支持"回滚到某个历史版本",即重新部署该版本。
-- 前置条件:已执行 V1.0.0 至 V1.0.9 脚本,MySQL 版本为 8.0。
-- 影响范围:扩展 release_application;不写入或删除业务数据。
-- 回滚方式:确认不存在 task_type='ROLLBACK' 的记录后,删除本脚本新增字段。

ALTER TABLE release_application
    ADD COLUMN task_type VARCHAR(16) NOT NULL DEFAULT 'DEPLOY' COMMENT '任务类型:DEPLOY 发布、ROLLBACK 回滚' AFTER version_no,
    ADD COLUMN rollback_from_id BIGINT NULL COMMENT '回滚目标发布记录主键,普通发布为空' AFTER task_type,
    ADD COLUMN rollback_from_version VARCHAR(32) NULL COMMENT '回滚目标发布记录的版本号快照,普通发布为空' AFTER rollback_from_id;
