-- 作者：laosuye
-- 用途：发布配置关联数据库配置，仅 JAR/WAR 生效；发布执行前自动执行关联库下未同步脚本。
-- 前置条件：已执行 V1.1.2__数据库脚本字段精简与状态调整.sql。
-- 影响范围：仅给 deployment_config 增加一个可空字段，存量配置保持未关联、行为不变。
-- 回滚方式：ALTER TABLE deployment_config DROP COLUMN database_config_id;

ALTER TABLE deployment_config
    ADD COLUMN database_config_id BIGINT NULL COMMENT '关联数据库配置主键，仅 JAR/WAR 可选，ZIP 不关联' AFTER host_group_id;

ALTER TABLE deployment_config
    ADD KEY idx_deployment_config_database (database_config_id);
