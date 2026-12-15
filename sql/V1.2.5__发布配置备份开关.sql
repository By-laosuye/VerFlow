-- 发布配置增加备份开关
-- 用途：允许单个发布配置关闭备份，关闭后发布时清理历史备份目录与临时上传目录，不再保留旧版本。
-- 前置条件：deployment_config 表已存在；脚本可重复执行。
-- 影响范围：仅新增一列，默认值为 1（开启备份），存量发布配置行为保持不变。
-- 回滚方式：ALTER TABLE deployment_config DROP COLUMN backup_enabled;

ALTER TABLE deployment_config
    ADD COLUMN backup_enabled TINYINT NOT NULL DEFAULT 1 COMMENT '是否需要备份：1-备份当前版本，0-不备份且发布前清理历史备份与临时目录' AFTER max_parallelism;
