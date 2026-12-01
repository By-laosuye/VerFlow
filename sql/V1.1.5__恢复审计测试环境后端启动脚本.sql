-- 作者：laosuye
-- 用途：修正 V1.1.4 对“审计测试环境后端”启动脚本的误清理，恢复用户明确填写的 start.sh。
-- 前置条件：已执行 V1.1.4。
-- 影响范围：仅更新发布配置“审计测试环境后端”的 startScript 参数当前有效行。
-- 回滚方式：将 plain_value 置回 NULL，发布时运行时仍会回退到 start.sh。

UPDATE deployment_config_variable v
JOIN deployment_config c ON c.id = v.deployment_config_id AND c.delete_flag = 0
SET v.plain_value = 'start.sh'
WHERE c.config_name = '审计测试环境后端'
  AND v.variable_key = 'startScript'
  AND v.delete_flag = 0
  AND (v.plain_value IS NULL OR v.plain_value = '');
