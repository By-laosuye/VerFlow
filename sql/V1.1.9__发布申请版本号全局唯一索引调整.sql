-- 作者：laosuye
-- 用途：修复发布申请及其主机快照删除时报唯一键冲突（Duplicate entry），根因是逻辑删除标记只有 0/1 两值，
--       同一业务键“删除后重建再删除”会撞上历史残留的 (key, 1) 记录。
-- 前置条件：已执行 V1.0.8、V1.0.9 脚本；代码侧 selectMaxVersionSequence 已去掉 delete_flag = 0 条件。
-- 影响范围：
--   1. 物理删除同一版本号下 delete_flag = 1 的重复发布申请及其关联的 release_application_host 记录；
--   2. release_application：删除 uk_release_application_version_delete (version_no, delete_flag) 组合唯一索引，
--      新增 uk_release_application_version (version_no) 单列全局唯一索引；
--   3. release_application_host：物理删除同一(申请,主机)下 delete_flag = 1 的重复快照，
--      把 uk_release_application_host_delete 组合唯一索引改为普通查询索引；
--   4. 全库其余含 delete_flag 的组合唯一索引统一整改：系统生成、不复用的编号类
--      （build_task.task_no、release_application.execution_no）改为单列唯一索引；用户录入的业务键类
--      （application_source_config.application_id、database_config.config_name、system_config.config_key）
--      改为普通查询索引。
-- 回滚方式：release_application 执行 DROP INDEX uk_release_application_version,
--           ADD UNIQUE KEY uk_release_application_version_delete (version_no, delete_flag) 恢复旧索引；
--           release_application_host 执行 DROP INDEX idx_release_application_host_application_host_delete,
--           ADD UNIQUE KEY uk_release_application_host_delete (release_application_id, host_id, delete_flag) 恢复旧索引；
--           其余 5 个索引按下方各 DROP/ADD 语句反向执行即可恢复；
--           被物理删除的历史记录无法自动恢复，如需恢复须从数据库备份取回。

-- 清理重复数据：若同一版本号同时存在未删除与已删除记录，只保留未删除的有效记录，
-- 物理删除已删除的重复记录。先清理关联主机快照，再清理主记录，避免留下孤儿数据。
DELETE h FROM release_application_host h
INNER JOIN release_application a ON h.release_application_id = a.id
INNER JOIN release_application keep ON keep.version_no = a.version_no AND keep.delete_flag = 0
WHERE a.delete_flag = 1;

DELETE a FROM release_application a
INNER JOIN release_application keep ON keep.version_no = a.version_no AND keep.delete_flag = 0
WHERE a.delete_flag = 1;

-- 组合唯一索引允许 (version_no, 0) 与 (version_no, 1) 并存，是本次冲突的根因。
-- 改为 version_no 单列唯一后，同一版本号至多存在一条记录，删除操作不再撞唯一键。
ALTER TABLE release_application
    DROP INDEX uk_release_application_version_delete,
    ADD UNIQUE KEY uk_release_application_version (version_no) COMMENT '发布版本号全局唯一索引,防止版本号被重复分配';

-- 主机快照随发布申请修改反复“删旧插新”，同一(申请,主机)可能留下多条 delete_flag = 1 的历史，
-- 再次删除时会撞唯一键。清理时只保留未删除的有效快照。
DELETE FROM release_application_host
WHERE (release_application_id, host_id) IN (
    SELECT release_application_id, host_id FROM (
        SELECT release_application_id, host_id
        FROM release_application_host
        GROUP BY release_application_id, host_id
        HAVING COUNT(*) > 1
    ) AS duplicated
)
AND delete_flag = 1;

-- 主机快照不能用单列唯一：修改申请需要“删旧插新”，单列唯一会让插新快照失败。
-- 业务层已校验同一申请内主机不重复，改为普通查询索引即可。
ALTER TABLE release_application_host
    DROP INDEX uk_release_application_host_delete,
    ADD INDEX idx_release_application_host_application_host_delete (release_application_id, host_id, delete_flag)
        COMMENT '发布申请主机与逻辑删除查询索引';

-- 以下 5 张表均无重复数据，无需清理，直接改索引。
-- 系统生成、带随机段、生成时已查重的编号：改为单列唯一索引，根治组合键冲突。
ALTER TABLE build_task
    DROP INDEX uk_build_task_no_delete,
    ADD UNIQUE KEY uk_build_task_no (task_no) COMMENT '打包任务号全局唯一索引';

ALTER TABLE release_application
    DROP INDEX uk_release_application_execution_delete,
    ADD UNIQUE KEY uk_release_application_execution (execution_no) COMMENT '发布执行编号全局唯一索引';

-- 用户录入的业务键：逻辑删除标记只有 0/1，删除后重建再删会撞唯一键；
-- 业务层已保证不重复，统一改为普通查询索引（与 V1.1.4 处理 deployment_config 一致）。
ALTER TABLE application_source_config
    DROP INDEX uk_application_source_application_delete,
    ADD INDEX idx_application_source_application_delete (application_id, delete_flag)
        COMMENT '应用代码来源与逻辑删除查询索引';

ALTER TABLE database_config
    DROP INDEX uk_database_config_name_delete,
    ADD INDEX idx_database_config_name_delete (config_name, delete_flag)
        COMMENT '数据库配置名与逻辑删除查询索引';

ALTER TABLE system_config
    DROP INDEX uk_system_config_key_delete,
    ADD INDEX idx_system_config_key_delete (config_key, delete_flag)
        COMMENT '系统配置键与逻辑删除查询索引';
