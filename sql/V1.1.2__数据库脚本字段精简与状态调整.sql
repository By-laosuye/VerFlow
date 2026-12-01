-- 作者：laosuye
-- 用途：将数据库脚本由「名称+版本」模型改为「日期+同步状态」清单模型，支持按日期排序、批量下载与一键执行。
-- 前置条件：已执行 V1.1.1__数据库脚本执行模块.sql，且 db_script 现存数据已确认无需保留脚本名称与版本号。
-- 影响范围：仅修改 db_script 表结构、状态取值与索引；database_config、db_script_execution 不变。
-- 回滚方式：按下方注释逆向执行；状态回退为 未同步→待执行、已同步→已执行、失败→失败；字段 script_name/script_version 为非空字段，回滚前需为空表或补齐占位值。

-- 1. 新增脚本业务日期字段，先允许为空以便历史数据回填。
ALTER TABLE db_script
    ADD COLUMN script_date DATE NULL COMMENT '脚本业务日期，决定执行顺序，允许同日多条' AFTER id;

-- 2. 历史数据回填：优先取版本号前 8 位日期，取不到则回退到创建日期。
UPDATE db_script
SET script_date = CASE
    WHEN script_version REGEXP '^[0-9]{8}' THEN STR_TO_DATE(LEFT(script_version, 8), '%Y%m%d')
    ELSE DATE(create_time)
    END
WHERE script_date IS NULL;

-- 3. 日期回填完成后改为必填。
ALTER TABLE db_script
    MODIFY COLUMN script_date DATE NOT NULL COMMENT '脚本业务日期，决定执行顺序，允许同日多条';

-- 4. 历史状态迁移：待执行→未同步、已执行→已同步；失败保持失败，禁用保持禁用。
UPDATE db_script SET status = '未同步' WHERE status = '待执行';
UPDATE db_script SET status = '已同步' WHERE status = '已执行';

-- 5. 去掉不再使用的脚本名称与版本号及版本唯一键；脚本唯一性改由「数据库+日期」清单承载，不强约束。
ALTER TABLE db_script DROP INDEX uk_db_script_version;
ALTER TABLE db_script DROP COLUMN script_name, DROP COLUMN script_version;

-- 6. 状态字段注释同步为三态；执行中作为内部瞬时态保留，禁用不再对外暴露。
ALTER TABLE db_script
    MODIFY COLUMN status VARCHAR(16) NOT NULL DEFAULT '未同步'
    COMMENT '脚本状态：未同步、已同步、失败；执行中为内部瞬时态，禁用不再使用';

-- 7. 索引调整：按数据库+日期+删除标记查询，支撑列表排序与一键执行扫描。
ALTER TABLE db_script DROP INDEX idx_db_script_status, DROP INDEX idx_db_script_database;
ALTER TABLE db_script ADD KEY idx_db_script_date (database_config_id, script_date, delete_flag);
