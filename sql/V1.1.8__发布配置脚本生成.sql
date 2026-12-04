-- 脚本用途：为发布配置增加「平台生成启动/停止脚本」所需的存储字段。
-- 执行前置：已执行 V1.1.7，deployment_config 表存在；无需停服，可在线执行。
-- 影响范围：仅新增 4 个字段，不改动存量数据；存量配置 script_mode 默认为 0（手工维护脚本），行为与改造前完全一致。
-- 回滚方式：确认没有配置使用平台生成模式（script_mode = 1）后执行：
--   ALTER TABLE deployment_config
--       DROP COLUMN stop_script_content,
--       DROP COLUMN start_script_content,
--       DROP COLUMN script_config_json,
--       DROP COLUMN script_mode;

ALTER TABLE deployment_config
    ADD COLUMN script_mode TINYINT NOT NULL DEFAULT 0 COMMENT '启动脚本维护方式：0-手工维护，1-平台生成并在每次发布时覆盖' AFTER remark,
    ADD COLUMN script_config_json TEXT NULL COMMENT '平台生成脚本的参数快照（JSON），含脚本形态、JAVA/JVM 参数与容器路径' AFTER script_mode,
    ADD COLUMN start_script_content TEXT NULL COMMENT '最近一次渲染的 start.sh 内容，仅用于页面回显，发布时以申请快照为准' AFTER script_config_json,
    ADD COLUMN stop_script_content TEXT NULL COMMENT '最近一次渲染的 stop.sh 内容，仅用于页面回显，发布时以申请快照为准' AFTER start_script_content;
