-- 作者:laosuye
-- 用途:创建定时任务表,持久化定时发布、定时删除发布记录等任务的定义、调度状态与执行结果。
-- 前置条件:已执行 V1.0.0 至 V1.2.0 脚本,且 MySQL 版本为 8.0。
-- 影响范围:新增 scheduled_task 一张业务表;不写入任何业务数据。
-- 回滚方式:确认不存在待触发或执行中的定时任务后,执行 DROP TABLE scheduled_task。

CREATE TABLE IF NOT EXISTS scheduled_task (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    task_no VARCHAR(64) NOT NULL COMMENT '任务编号,平台生成,格式 ST+yyyyMMdd+序号,全局唯一',
    task_type VARCHAR(32) NOT NULL COMMENT '任务类型编码:RELEASE_PUBLISH-定时发布,RELEASE_DELETE-定时删除发布记录;扩展类型由处理器自行声明',
    title VARCHAR(128) NOT NULL COMMENT '任务标题,页面列表展示用',
    remark VARCHAR(500) NULL COMMENT '备注,描述定时任务用途',
    biz_type VARCHAR(32) NULL COMMENT '业务对象类型,如 RELEASE_APPLICATION;通用任务可为空',
    biz_id BIGINT NULL COMMENT '业务对象主键,批量任务取第一个目标主键作为代表值;通用任务可为空',
    payload_json TEXT NULL COMMENT '执行参数快照 JSON,创建时固化,不含任何凭证或密钥明文',
    scheduled_time DATETIME NOT NULL COMMENT '计划执行时间,服务端本地时间',
    status VARCHAR(16) NOT NULL DEFAULT '待排队' COMMENT '调度状态,沿用平台统一任务状态:待排队、执行中、成功、失败、已取消、超时',
    retry_count INT NOT NULL DEFAULT 0 COMMENT '已重试次数,每次重新领取执行时加一',
    max_retry INT NOT NULL DEFAULT 3 COMMENT '最大重试次数,达到上限后转失败终态',
    next_retry_time DATETIME NULL COMMENT '下次重试时间,非空表示当前处于重试等待;为空且状态为待排队表示首次执行',
    last_execute_time DATETIME NULL COMMENT '最近一次实际派发执行时间',
    finish_time DATETIME NULL COMMENT '任务进入终态的时间',
    execution_no VARCHAR(64) NULL COMMENT '关联的业务执行编号,如发布执行编号,便于追溯',
    result_json TEXT NULL COMMENT '执行结果摘要 JSON,批量删除记录时逐条保存成功与失败明细',
    last_error VARCHAR(1000) NULL COMMENT '最近一次失败的脱敏原因摘要,成功时为空',
    idempotent_key VARCHAR(128) NOT NULL COMMENT '幂等键,前端请求编号或平台按任务类型与目标生成,全局唯一防重复创建',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键:0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键:0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记:0-未删除,1-已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_scheduled_task_no (task_no) COMMENT '任务编号唯一索引,防止编号重复分配',
    UNIQUE KEY uk_scheduled_task_idempotent (idempotent_key) COMMENT '幂等键唯一索引,防止重复创建同一任务',
    KEY idx_scheduled_task_due (status, scheduled_time, next_retry_time, delete_flag) COMMENT '到期扫描索引,按状态与时间快速取出待触发任务',
    KEY idx_scheduled_task_biz (biz_type, biz_id, delete_flag) COMMENT '业务对象反查索引,判断同一目标是否已有未终态任务',
    KEY idx_scheduled_task_create_time (create_time, delete_flag) COMMENT '列表按创建时间倒序查询索引',
    KEY idx_scheduled_task_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='定时任务表';
