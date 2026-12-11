-- 作者：laosuye
-- 用途：新增站内消息中心两张表。sys_message 保存消息主体（同一业务事件只有一条），
--       sys_message_receiver 保存消息与接收人的关系，已读状态挂在关系上，保证多接收人互不影响。
-- 前置条件：已执行 V1.0.0 至 V1.1.9 脚本，且 MySQL 版本为 8.0。
-- 影响范围：新增 sys_message 与 sys_message_receiver 两张业务表；不写入任何业务数据，也不改动现有业务表。
-- 回滚方式：确认无需保留消息后，先 DROP TABLE sys_message_receiver，再 DROP TABLE sys_message。

CREATE TABLE IF NOT EXISTS sys_message (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    message_type VARCHAR(32) NOT NULL COMMENT '事件类型编码：RELEASE_SUCCESS/RELEASE_FAILED/RELEASE_TIMEOUT/RELEASE_CANCELLED/BUILD_SUCCESS/BUILD_FAILED/DB_SCRIPT_FAILED/TASK_RECOVERED',
    event_level VARCHAR(8) NOT NULL COMMENT '消息等级：INFO-普通、WARN-警告、ERROR-失败，决定图标颜色与后续渠道路由',
    title VARCHAR(128) NOT NULL COMMENT '消息标题，渲染后固定，如「发布失败：督查工作台 · 测试环境」',
    content TEXT NOT NULL COMMENT '消息正文，已脱敏，单条上限 2000 字符；不含包路径、主机地址、脚本全文与日志片段',
    business_type VARCHAR(32) NULL COMMENT '业务对象类型：RELEASE_APPLICATION/BUILD_TASK/DB_SCRIPT/SYSTEM',
    business_id BIGINT NULL COMMENT '业务主键，用于从业务页反查消息与跳转定位',
    business_no VARCHAR(64) NULL COMMENT '业务编号快照：发布版本号、构建任务号、执行编号',
    link_path VARCHAR(255) NULL COMMENT '站内跳转路径，由服务端渲染器生成，只允许内置白名单前缀与白名单参数',
    dedup_key VARCHAR(128) NOT NULL COMMENT '幂等键，同一业务事件重复投递只保留一条；由事件类型与业务编号拼装',
    source VARCHAR(16) NOT NULL DEFAULT 'SYSTEM' COMMENT '消息来源：SYSTEM-任务终态自动产生、USER-用户主动触发（首期不使用，仅占位）',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除',
    PRIMARY KEY (id),
    UNIQUE KEY uk_message_dedup (dedup_key) COMMENT '幂等键唯一索引，重复投递由唯一冲突拦截',
    KEY idx_message_time (create_time) COMMENT '按创建时间倒序分页索引',
    KEY idx_message_business (business_type, business_id) COMMENT '从业务页反查消息索引',
    KEY idx_message_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='站内消息主体表：一条业务事件对应一条消息，与接收人无关';

CREATE TABLE IF NOT EXISTS sys_message_receiver (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
    message_id BIGINT NOT NULL COMMENT '关联的消息主体主键',
    receiver_user_id BIGINT NOT NULL COMMENT '接收人用户主键',
    receiver_name VARCHAR(64) NOT NULL COMMENT '接收人显示名快照，用户改名或停用后历史消息仍可读',
    read_flag TINYINT NOT NULL DEFAULT 0 COMMENT '已读标记：0-未读，1-已读；状态只向前，不支持标回未读',
    read_time DATETIME NULL COMMENT '首次置为已读的时间，重复置位不改写',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    create_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '创建人用户主键：0-系统用户',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
    update_user_id BIGINT NOT NULL DEFAULT 0 COMMENT '更新人用户主键：0-系统用户',
    delete_flag TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除标记：0-未删除，1-已删除；用户删除消息只删自己的关系记录',
    PRIMARY KEY (id),
    UNIQUE KEY uk_message_receiver (message_id, receiver_user_id) COMMENT '同一消息同一接收人唯一，防止重复投递重复计数',
    KEY idx_receiver_unread (receiver_user_id, read_flag, message_id) COMMENT '未读计数与未读列表主力索引',
    KEY idx_receiver_message (message_id) COMMENT '按消息反查接收人索引',
    KEY idx_receiver_delete_flag (delete_flag) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_unicode_ci
  COMMENT='消息接收关系表：一条消息可对应多个接收人，已读状态按人独立维护';

-- 说明：消息主体不随接收关系删除，避免一个人清空消息导致其他接收人看不到；
--      用户删除消息时只对 sys_message_receiver 做逻辑删除。
