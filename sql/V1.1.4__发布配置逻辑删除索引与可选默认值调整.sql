-- 作者：laosuye
-- 用途：修复发布配置编辑保存时逻辑删除唯一键冲突，并清理服务端自动补写的默认目录值。
-- 前置条件：已执行 V1.0.7 与 V1.1.3 脚本。
-- 影响范围：
--   1. deployment_config_host / deployment_config_variable 的“配置/主机或参数键/delete_flag”唯一索引改为普通索引；
--   2. 将历史自动补写的 uploadDirectory、deployDirectory、scriptDirectory 默认值“.”置空。
-- 回滚方式：恢复唯一索引需先清理重复逻辑删除历史行；默认值无需回滚，发布时仍由运行时代码提供相同默认行为。

-- 逻辑删除标记只有 0/1 两个值，同一业务键被删除一次后，再次删除会撞唯一索引。
-- 业务层已校验主机与参数键不重复，因此这里改为普通索引即可。
ALTER TABLE deployment_config_host
    DROP INDEX uk_deployment_config_host_delete,
    ADD INDEX idx_deployment_config_host_config_host_delete (deployment_config_id, host_id, delete_flag)
        COMMENT '发布配置主机与逻辑删除查询索引';

ALTER TABLE deployment_config_variable
    DROP INDEX uk_deployment_config_variable_delete,
    ADD INDEX idx_deployment_config_variable_config_key_delete (deployment_config_id, variable_key, delete_flag)
        COMMENT '配置参数与逻辑删除查询索引';

-- 这三个目录默认值原本由服务端在参数留空时自动补写，页面会误回显为用户填写过的值。
-- 发布执行时 ReleaseDeployPlan 仍会按相同默认值处理，因此清空存储值不改变运行行为。
-- 启动脚本和日志路径不在此处清理：它们可能是用户明确填写的值。
UPDATE deployment_config_variable
SET plain_value = NULL
WHERE (variable_key = 'uploadDirectory' AND plain_value = '.')
   OR (variable_key = 'deployDirectory' AND plain_value = '.')
   OR (variable_key = 'scriptDirectory' AND plain_value = '.');
