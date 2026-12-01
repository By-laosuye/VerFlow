-- 作者：laosuye
-- 用途：VerFlow 项目完整数据库结构导出，供开源交付、环境搭建与结构核对使用。
-- 来源：从 verflow 库通过 information_schema 与 SHOW CREATE TABLE 原样导出，含 21 张表的全部字段、索引、注释与表选项。
-- 导出时间：2026-12-01
-- 前置条件：MySQL 8.0；建议数据库字符集 utf8mb4、排序规则 utf8mb4_unicode_ci。
-- 使用说明：
--   1. 本文件仅含结构（DDL），不含任何业务数据、账号数据或凭证明文。
--   2. 各表的 AUTO_INCREMENT=N 为导出实例的当前自增值，仅作还原参考；新建库可保留或删除。
--   3. 实际初始化请按 sql/ 目录下 V1.0.0 至 V1.1.6 的增量脚本顺序执行，本文件用于整体结构视图。
--   4. 所有业务表统一包含 id / create_time / create_user_id / update_time / update_user_id / delete_flag 六个审计字段。
-- 回滚方式：本文件为只读导出，不执行任何写入；如需清理按本文件建库的结果，逐个 DROP TABLE 即可。

-- ============================================================
-- 表清单（共 21 张，字段合计 339 个）
-- ============================================================
-- | 表名                          | 说明                                   | 字段数 |
-- | application                   | 业务应用基础信息表                     | 13 |
-- | application_source_config     | 应用 Git 代码来源配置表                 | 11 |
-- | build_artifact                | 构建制品归档表                         | 14 |
-- | build_config                  | 应用受控构建配置表                     | 20 |
-- | build_config_step             | 应用受控构建步骤表                     | 14 |
-- | build_task                    | 打包任务及不可变构建快照表             | 25 |
-- | database_config               | 数据库配置表                           | 17 |
-- | db_script                     | 数据库脚本表                           | 15 |
-- | db_script_execution           | 数据库脚本执行记录表                   | 18 |
-- | deployment_config             | 应用发布配置表                         | 15 |
-- | deployment_config_host        | 发布配置目标主机关联表                 | 8  |
-- | deployment_config_variable    | 应用发布配置受控参数表                 | 14 |
-- | environment                   | 部署环境配置表                         | 11 |
-- | git_credential                | Git 仓库认证凭证表                     | 13 |
-- | host                          | 目标主机配置表                         | 17 |
-- | host_group                    | 主机分组表                             | 9  |
-- | release_application           | 发布申请表                             | 41 |
-- | release_application_host      | 发布申请目标主机快照表                 | 20 |
-- | sys_operation_log             | 操作日志表                             | 23 |
-- | sys_user                      | 系统用户表                             | 12 |
-- | system_config                 | 全局系统配置表                         | 9  |
-- ============================================================


-- ----------------------------
-- 1. application 业务应用基础信息表
-- ----------------------------
CREATE TABLE `application` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `application_code` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '应用编码，逻辑未删除记录内唯一，创建后不可修改',
  `application_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '应用名称',
  `application_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '应用类型：ZIP-前端静态资源压缩包，JAR-Java Jar 包，WAR-Java War 包',
  `repository_url` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '应用默认 Git 仓库地址，新增打包配置时回填，可由环境配置覆盖',
  `artifact_source_path` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '应用默认构建产物相对路径，新增打包配置时回填，可由环境配置覆盖',
  `artifact_name_rule` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '应用默认包文件名，新增打包配置时回填，可由环境配置覆盖',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '应用备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_application_code_delete` (`application_code`,`delete_flag`) COMMENT '应用编码与逻辑删除查询索引',
  KEY `idx_application_type_delete` (`application_type`,`delete_flag`) COMMENT '应用类型与逻辑删除查询索引',
  KEY `idx_application_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='业务应用基础信息表';


-- ----------------------------
-- 2. application_source_config 应用 Git 代码来源配置表
-- ----------------------------
CREATE TABLE `application_source_config` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `application_id` bigint NOT NULL COMMENT '所属应用主键，逻辑未删除记录内唯一',
  `repository_url` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Git 仓库地址，仅允许受控 HTTPS、SSH 协议或 Git SSH 地址',
  `git_credential_id` bigint DEFAULT NULL COMMENT 'Git 凭证主键，公开仓库可为空',
  `default_branch` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '默认 Git 分支名称',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '代码来源备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_application_source_application_delete` (`application_id`,`delete_flag`) COMMENT '同一应用仅允许一份未删除代码来源配置',
  KEY `idx_application_source_credential_delete` (`git_credential_id`,`delete_flag`) COMMENT 'Git 凭证引用查询索引',
  KEY `idx_application_source_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='应用 Git 代码来源配置表';


-- ----------------------------
-- 3. build_artifact 构建制品归档表
-- ----------------------------
CREATE TABLE `build_artifact` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `build_task_id` bigint NOT NULL COMMENT '所属成功打包任务主键',
  `application_id` bigint NOT NULL COMMENT '所属应用主键',
  `artifact_name` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '制品下载文件名',
  `artifact_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '制品类型：ZIP、JAR、WAR',
  `storage_path` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '相对构建根目录的受控制品路径',
  `file_size` bigint NOT NULL COMMENT '文件大小，单位字节',
  `sha256` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '文件 SHA-256 完整性校验值',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '制品状态：AVAILABLE、DELETED',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_build_artifact_task_delete` (`build_task_id`,`delete_flag`) COMMENT '任务制品查询索引',
  KEY `idx_build_artifact_application_delete` (`application_id`,`delete_flag`) COMMENT '应用制品查询索引',
  KEY `idx_build_artifact_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=13 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='构建制品归档表';


-- ----------------------------
-- 4. build_config 应用受控构建配置表
-- ----------------------------
CREATE TABLE `build_config` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `config_code` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '构建配置编码，创建后不可修改，逻辑未删除记录内唯一',
  `config_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '构建配置名称',
  `application_id` bigint NOT NULL COMMENT '所属应用主键',
  `environment_id` bigint NOT NULL COMMENT '关联环境主键，同一应用同一环境仅允许一份启用或停用的构建配置',
  `repository_url` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '本构建配置使用的 Git 仓库地址',
  `git_credential_id` bigint DEFAULT NULL COMMENT '本构建配置使用的 Git 凭证主键，公开仓库可为空',
  `default_branch` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '本构建配置使用的 Git 分支名称',
  `build_tool` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '构建工具：MAVEN、NPM、PNPM',
  `artifact_source_path` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '相对 Git 工作目录的构建产物来源路径',
  `artifact_packaging_mode` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '制品归档方式：FILE 或 DIRECTORY_TO_ZIP',
  `artifact_name_rule` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '制品归档名称规则，仅允许有限占位符',
  `timeout_seconds` int NOT NULL DEFAULT '600' COMMENT '整体构建超时时间，单位秒，默认10分钟',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '构建配置状态：1-启用，0-停用',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '构建配置备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `uk_build_config_code_delete` (`config_code`,`delete_flag`) COMMENT '构建配置编码唯一查询索引',
  KEY `idx_build_config_app_env_delete` (`application_id`,`environment_id`,`delete_flag`) COMMENT '应用环境构建配置查询索引',
  KEY `idx_build_config_status_delete` (`status`,`delete_flag`) COMMENT '构建配置状态查询索引',
  KEY `idx_build_config_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引',
  KEY `idx_build_config_credential_delete` (`git_credential_id`,`delete_flag`) COMMENT 'Git 凭证引用查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='应用受控构建配置表';


-- ----------------------------
-- 5. build_config_step 应用受控构建步骤表
-- ----------------------------
CREATE TABLE `build_config_step` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `build_config_id` bigint NOT NULL COMMENT '所属构建配置主键',
  `step_order` int NOT NULL COMMENT '构建步骤顺序，从1开始且同一构建配置内唯一',
  `step_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '构建步骤名称',
  `operation_type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '受控操作类型：MAVEN_EXECUTE、NPM_INSTALL、NPM_RUN、PNPM_INSTALL、PNPM_RUN',
  `arguments_json` json NOT NULL COMMENT '受控工具参数 JSON 字符串数组，禁止保存 Shell 命令文本',
  `working_directory` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '相对 Git 工作目录的步骤执行目录，为空表示根目录',
  `timeout_seconds` int DEFAULT NULL COMMENT '可选单步骤超时秒数，为空时继承构建配置超时',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '构建步骤备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `uk_build_config_step_order_delete` (`build_config_id`,`step_order`,`delete_flag`) COMMENT '构建配置步骤顺序唯一查询索引',
  KEY `idx_build_config_step_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='应用受控构建步骤表';


-- ----------------------------
-- 6. build_task 打包任务及不可变构建快照表
-- ----------------------------
CREATE TABLE `build_task` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `task_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '任务号，逻辑未删除范围内唯一',
  `build_config_id` bigint NOT NULL COMMENT '发起时构建配置主键，仅用于关联查询',
  `application_id` bigint NOT NULL COMMENT '应用主键快照索引字段',
  `environment_id` bigint NOT NULL COMMENT '环境主键快照索引字段',
  `application_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '应用名称快照',
  `environment_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '环境名称快照',
  `repository_url` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '仓库地址快照，不含凭证',
  `git_credential_id` bigint DEFAULT NULL COMMENT 'Git 凭证主键快照，不保存凭证明文',
  `branch_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '本次构建分支',
  `commit_id` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '实际拉取的完整提交 SHA',
  `commit_message` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '实际提交说明',
  `config_snapshot_json` json NOT NULL COMMENT '脱敏构建配置、步骤与制品规则快照',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '任务状态：待排队、执行中、成功、失败、已取消、超时',
  `failure_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '列表展示失败原因，不含敏感数据',
  `workspace_path` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '平台受控任务工作目录相对路径',
  `log_file_path` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '平台受控日志相对路径',
  `start_time` datetime DEFAULT NULL COMMENT '实际开始时间',
  `end_time` datetime DEFAULT NULL COMMENT '实际结束时间',
  `duration_seconds` int DEFAULT NULL COMMENT '执行耗时秒数',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_build_task_no_delete` (`task_no`,`delete_flag`) COMMENT '任务号与逻辑删除唯一索引',
  KEY `idx_build_task_app_status_create` (`application_id`,`status`,`create_time`,`delete_flag`) COMMENT '应用任务状态列表索引',
  KEY `idx_build_task_config_create` (`build_config_id`,`create_time`,`delete_flag`) COMMENT '构建配置历史查询索引',
  KEY `idx_build_task_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=17 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='打包任务及不可变构建快照表';


-- ----------------------------
-- 7. database_config 数据库配置表
-- ----------------------------
CREATE TABLE `database_config` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `config_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '数据库配置名称，逻辑未删除记录内唯一',
  `database_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'MYSQL' COMMENT '数据库类型，决定驱动与 JDBC 串拼接规则',
  `host` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '数据库 IP 或主机名',
  `port` int NOT NULL DEFAULT '3306' COMMENT '数据库端口',
  `jdbc_url` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '系统按类型+主机+端口+库名自动拼接的 JDBC 串',
  `database_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '数据库名',
  `username` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '数据库用户名',
  `password_cipher` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '加密后的数据库密码及初始化向量',
  `driver_class` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '按数据库类型自动匹配的 JDBC 驱动类名',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '配置状态：1-启用，0-禁用',
  `description` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '配置说明',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_database_config_name_delete` (`config_name`,`delete_flag`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='数据库配置表';


-- ----------------------------
-- 8. db_script 数据库脚本表
-- ----------------------------
CREATE TABLE `db_script` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `script_date` date NOT NULL COMMENT '脚本业务日期，决定执行顺序，允许同日多条',
  `database_config_id` bigint NOT NULL COMMENT '关联数据库配置主键',
  `provider` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '脚本提供人',
  `sql_content` longtext COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'SQL 内容',
  `checksum` char(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'SQL 内容 SHA-256，防止同版本脚本被改动',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '未同步' COMMENT '脚本状态：未同步、已同步、失败；执行中为内部瞬时态，禁用不再使用',
  `execution_count` int NOT NULL DEFAULT '0' COMMENT '累计执行次数',
  `last_execution_id` bigint DEFAULT NULL COMMENT '最近一次执行记录主键',
  `description` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '脚本说明',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_db_script_date` (`database_config_id`,`script_date`,`delete_flag`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='数据库脚本表';


-- ----------------------------
-- 9. db_script_execution 数据库脚本执行记录表
-- ----------------------------
CREATE TABLE `db_script_execution` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `script_id` bigint NOT NULL COMMENT '脚本主键',
  `database_config_id` bigint NOT NULL COMMENT '执行时关联的数据库配置主键',
  `execution_no` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '执行编号：手动执行为 MAN- 开头，发布触发时使用发布执行编号',
  `trigger_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '触发方式：MANUAL、RELEASE',
  `release_application_id` bigint DEFAULT NULL COMMENT '发布触发时关联的发布申请主键',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '执行状态：执行中、成功、失败',
  `started_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '开始时间',
  `end_time` datetime DEFAULT NULL COMMENT '结束时间',
  `duration_ms` bigint DEFAULT NULL COMMENT '执行耗时，单位毫秒',
  `executed_by` bigint NOT NULL DEFAULT '0' COMMENT '执行人用户主键：0-系统用户',
  `result_message` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '执行结果摘要，失败原因脱敏',
  `log_content` longtext COLLATE utf8mb4_unicode_ci COMMENT '执行日志正文，脱敏后随记录一并存储',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_db_script_execution_script` (`script_id`,`create_time`),
  KEY `idx_db_script_execution_database` (`database_config_id`,`create_time`),
  KEY `idx_db_script_execution_no` (`execution_no`)
) ENGINE=InnoDB AUTO_INCREMENT=9 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='数据库脚本执行记录表';


-- ----------------------------
-- 10. deployment_config 应用发布配置表
-- ----------------------------
CREATE TABLE `deployment_config` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `config_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '发布配置名称',
  `application_id` bigint NOT NULL COMMENT '所属应用主键',
  `environment_id` bigint NOT NULL COMMENT '目标环境主键',
  `host_group_id` bigint NOT NULL COMMENT '目标主机组主键',
  `database_config_id` bigint DEFAULT NULL COMMENT '关联数据库配置主键，仅 JAR/WAR 可选，ZIP 不关联',
  `deployment_mode` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '发布方式：SERIAL-串行，PARALLEL-有限并行',
  `max_parallelism` int NOT NULL DEFAULT '1' COMMENT '最大并行主机数，串行方式固定为1',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '状态：1-启用，0-停用',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布配置备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_deployment_config_application_environment` (`application_id`,`environment_id`,`delete_flag`) COMMENT '应用与环境发布配置查询索引',
  KEY `idx_deployment_config_environment_status` (`environment_id`,`status`,`delete_flag`) COMMENT '环境发布配置筛选索引',
  KEY `idx_deployment_config_host_group` (`host_group_id`,`delete_flag`) COMMENT '主机组引用查询索引',
  KEY `idx_deployment_config_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引',
  KEY `idx_deployment_config_database` (`database_config_id`)
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='应用发布配置表';


-- ----------------------------
-- 11. deployment_config_host 发布配置目标主机关联表
-- ----------------------------
CREATE TABLE `deployment_config_host` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `deployment_config_id` bigint NOT NULL COMMENT '所属发布配置主键',
  `host_id` bigint NOT NULL COMMENT '目标主机主键',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_deployment_config_host_config` (`deployment_config_id`,`delete_flag`) COMMENT '发布配置目标主机查询索引',
  KEY `idx_deployment_config_host_host` (`host_id`,`delete_flag`) COMMENT '主机被发布配置引用查询索引',
  KEY `idx_deployment_config_host_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引',
  KEY `idx_deployment_config_host_config_host_delete` (`deployment_config_id`,`host_id`,`delete_flag`) COMMENT '发布配置主机与逻辑删除查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='发布配置目标主机关联表';


-- ----------------------------
-- 12. deployment_config_variable 应用发布配置受控参数表
-- ----------------------------
CREATE TABLE `deployment_config_variable` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `deployment_config_id` bigint NOT NULL COMMENT '所属发布配置主键',
  `variable_key` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '受控参数键',
  `value_type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '参数类型：PATH、NAME、PORT、URL_PATH、ENUM、INTEGER、BOOLEAN、STATUS_CODES',
  `plain_value` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '非敏感参数值',
  `encrypted_value` text COLLATE utf8mb4_unicode_ci COMMENT '敏感参数加密值，本期不写入明文',
  `value_iv` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '敏感参数加密随机初始化向量',
  `sort_order` int NOT NULL COMMENT '参数展示顺序',
  `remark` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '参数说明',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_deployment_config_variable_config_sort` (`deployment_config_id`,`sort_order`,`delete_flag`) COMMENT '配置参数顺序查询索引',
  KEY `idx_deployment_config_variable_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引',
  KEY `idx_deployment_config_variable_config_key_delete` (`deployment_config_id`,`variable_key`,`delete_flag`) COMMENT '配置参数与逻辑删除查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=46 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='应用发布配置受控参数表';


-- ----------------------------
-- 13. environment 部署环境配置表
-- ----------------------------
CREATE TABLE `environment` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `environment_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '环境编码，逻辑未删除记录内唯一，创建后不可修改',
  `environment_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '环境名称',
  `spring_profile` varchar(96) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '可选的 Spring Profile 启动参数，例如-Dspring.profiles.active=prod',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '环境状态：1-启用，0-禁用',
  `description` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '环境说明',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_environment_code_delete` (`environment_code`,`delete_flag`) COMMENT '环境编码与逻辑删除查询索引',
  KEY `idx_environment_status_delete` (`status`,`delete_flag`) COMMENT '环境状态与逻辑删除查询索引',
  KEY `idx_environment_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=5 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='部署环境配置表';


-- ----------------------------
-- 14. git_credential Git 仓库认证凭证表
-- ----------------------------
CREATE TABLE `git_credential` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `credential_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Git 凭证名称，逻辑未删除记录内唯一',
  `credential_type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Git 凭证类型：USERNAME_PASSWORD 或 SSH_PRIVATE_KEY',
  `login_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Git 登录用户名，用户名密码和 SSH 私钥认证均必填',
  `encrypted_secret` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'AES-GCM 加密后的 Git 密码或 SSH 私钥，不可返回前端',
  `secret_iv` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'Git 凭证加密随机初始化向量，不可返回前端',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '凭证状态：1-启用，0-停用',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '凭证备注',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `uk_git_credential_name_delete` (`credential_name`,`delete_flag`) COMMENT 'Git 凭证名称与逻辑删除唯一查询索引',
  KEY `idx_git_credential_status_delete` (`status`,`delete_flag`) COMMENT 'Git 凭证状态查询索引',
  KEY `idx_git_credential_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='Git 仓库认证凭证表';


-- ----------------------------
-- 15. host 目标主机配置表
-- ----------------------------
CREATE TABLE `host` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `host_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '主机名称，逻辑未删除记录内唯一',
  `host_group_id` bigint NOT NULL COMMENT '所属主机分组主键',
  `host_address` varchar(255) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '主机 IP 地址或合法主机名',
  `ssh_port` int NOT NULL DEFAULT '22' COMMENT 'SSH 连接端口，范围1至65535',
  `login_user` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'SSH 登录用户名',
  `login_type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '登录方式：PASSWORD-密码登录，PRIVATE_KEY-私钥登录',
  `encrypted_login_secret` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'AES-GCM 加密后的密码或私钥内容',
  `login_secret_iv` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '密码或私钥加密随机初始化向量',
  `temp_directory` varchar(512) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '/tmp' COMMENT '目标主机上传临时目录',
  `remark` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '主机备注',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '主机状态：1-启用，0-禁用',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_host_name_delete` (`host_name`,`delete_flag`) COMMENT '主机名称与逻辑删除查询索引',
  KEY `idx_host_group_delete_flag` (`host_group_id`,`delete_flag`) COMMENT '按主机分组查询主机索引',
  KEY `idx_host_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='目标主机配置表';


-- ----------------------------
-- 16. host_group 主机分组表
-- ----------------------------
CREATE TABLE `host_group` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `group_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '主机分组名称，逻辑未删除记录内唯一',
  `description` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '主机分组说明',
  `is_default` tinyint NOT NULL DEFAULT '0' COMMENT '是否默认分组：1-是，0-否',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  KEY `idx_host_group_name_delete` (`group_name`,`delete_flag`) COMMENT '主机分组名称与逻辑删除查询索引',
  KEY `idx_host_group_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='主机分组表';


-- ----------------------------
-- 17. release_application 发布申请表
-- ----------------------------
CREATE TABLE `release_application` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `version_no` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '发布版本号,格式为 yyyyMMdd.V序号,同一天内递增',
  `task_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'DEPLOY' COMMENT '任务类型:DEPLOY 发布、ROLLBACK 回滚',
  `rollback_from_id` bigint DEFAULT NULL COMMENT '回滚目标发布记录主键,普通发布为空',
  `rollback_from_version` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '回滚目标发布记录的版本号快照,普通发布为空',
  `application_id` bigint NOT NULL COMMENT '应用主键',
  `application_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '应用名称快照',
  `application_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '应用类型快照:ZIP-前端静态资源,JAR-Java 应用,WAR-Web 应用',
  `environment_id` bigint NOT NULL COMMENT '目标环境主键',
  `environment_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '环境名称快照',
  `deployment_config_id` bigint NOT NULL COMMENT '发布配置主键,仅用于追溯,执行时以快照为准',
  `deployment_config_snapshot_json` text COLLATE utf8mb4_unicode_ci COMMENT '发布配置与受控参数脱敏快照,不含任何凭证或密钥明文',
  `package_source_type` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '发布包来源:UPLOAD-上传新包,BUILD_ARTIFACT-打包产物,HISTORY-历史包,ONLINE_BUILD-在线打包',
  `artifact_id` bigint DEFAULT NULL COMMENT '引用的构建产物主键,仅打包产物来源写入',
  `build_config_id` bigint DEFAULT NULL COMMENT '在线打包使用的构建配置主键,仅在线打包来源写入',
  `branch_name` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '在线打包选择的 Git 分支,仅在线打包来源写入',
  `commit_id` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '在线打包最近一次提交号快照',
  `commit_message` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '在线打包最近一次提交说明快照',
  `commit_author` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '在线打包最近一次提交作者快照',
  `commit_time` datetime DEFAULT NULL COMMENT '在线打包最近一次提交时间快照',
  `package_name` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布包文件名快照,在线打包尚未生成产物时为空',
  `package_path` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '相对受控制品根目录的发布包存储路径',
  `package_size` bigint NOT NULL DEFAULT '0' COMMENT '发布包字节大小,在线打包尚未生成产物时为0',
  `package_sha256` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布包 SHA-256 完整性校验值',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '待排队' COMMENT '统一任务状态:待排队、执行中、成功、失败、已取消、超时',
  `execution_no` varchar(40) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布执行编号,全局唯一,执行开始后生成',
  `build_task_id` bigint DEFAULT NULL COMMENT '在线打包来源生成的构建任务主键',
  `current_step` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '当前发布全局步骤编码',
  `start_time` datetime DEFAULT NULL COMMENT '发布实际开始执行时间',
  `end_time` datetime DEFAULT NULL COMMENT '发布实际结束执行时间',
  `duration_seconds` int DEFAULT NULL COMMENT '发布执行耗时,单位秒',
  `failure_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布失败或超时的脱敏摘要',
  `log_file_path` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '相对发布任务受控根目录的日志文件路径',
  `content` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布内容,描述本次功能、修复点或影响范围',
  `description` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '发布说明,描述后续执行时的注意事项',
  `rollback_description` varchar(1000) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '回滚说明,记录回退包与人工操作步骤',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键:0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键:0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记:0-未删除,1-已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_release_application_version_delete` (`version_no`,`delete_flag`) COMMENT '发布版本号唯一索引,防止同一天重复版本号',
  UNIQUE KEY `uk_release_application_execution_delete` (`execution_no`,`delete_flag`) COMMENT '发布执行编号唯一索引',
  KEY `idx_release_application_scope_status` (`application_id`,`environment_id`,`status`,`delete_flag`) COMMENT '应用、环境与状态筛选索引',
  KEY `idx_release_application_create_time` (`create_time`,`delete_flag`) COMMENT '列表按申请时间倒序查询索引',
  KEY `idx_release_application_deployment_config` (`deployment_config_id`,`delete_flag`) COMMENT '发布配置引用查询索引',
  KEY `idx_release_application_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引',
  KEY `idx_release_application_status_create` (`status`,`create_time`,`delete_flag`) COMMENT '执行状态与创建时间查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=18 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='发布申请表';


-- ----------------------------
-- 18. release_application_host 发布申请目标主机快照表
-- ----------------------------
CREATE TABLE `release_application_host` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `release_application_id` bigint NOT NULL COMMENT '所属发布申请主键',
  `host_id` bigint NOT NULL COMMENT '主机主键,仅用于追溯,执行时以主机快照为准',
  `host_name` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '主机名称快照',
  `host_address` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '主机地址快照',
  `ssh_port` int NOT NULL COMMENT 'SSH 端口快照',
  `host_snapshot_json` text COLLATE utf8mb4_unicode_ci COMMENT '主机连接信息脱敏快照,不保存密码与私钥明文',
  `sort_order` int NOT NULL DEFAULT '0' COMMENT '发布顺序,决定串行或有限并行的调度次序',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT '待排队' COMMENT '主机发布状态:待排队、执行中、成功、失败、已取消、超时',
  `current_step` varchar(32) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '当前或最后执行的主机步骤编码',
  `start_time` datetime DEFAULT NULL COMMENT '主机实际开始执行时间',
  `end_time` datetime DEFAULT NULL COMMENT '主机实际结束执行时间',
  `duration_seconds` int DEFAULT NULL COMMENT '主机执行耗时,单位秒',
  `failure_reason` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '主机失败或超时的脱敏摘要',
  `backup_path` varchar(512) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '相对目标主机受控部署根目录的备份路径',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键:0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键:0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记:0-未删除,1-已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_release_application_host_delete` (`release_application_id`,`host_id`,`delete_flag`) COMMENT '同一申请内主机唯一索引',
  KEY `idx_release_application_host_application` (`release_application_id`,`sort_order`,`delete_flag`) COMMENT '按申请读取发布顺序索引',
  KEY `idx_release_application_host_host` (`host_id`,`delete_flag`) COMMENT '主机引用查询索引',
  KEY `idx_release_application_host_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引',
  KEY `idx_release_application_host_status` (`release_application_id`,`status`,`delete_flag`) COMMENT '按发布申请查询主机执行状态索引'
) ENGINE=InnoDB AUTO_INCREMENT=19 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='发布申请目标主机快照表';


-- ----------------------------
-- 19. sys_operation_log 操作日志表
-- ----------------------------
CREATE TABLE `sys_operation_log` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `operation_time` datetime NOT NULL COMMENT '操作发生时间',
  `operator_user_id` bigint NOT NULL DEFAULT '0' COMMENT '操作人用户主键：0-系统自动动作',
  `operator_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '操作人显示名快照，用户改名或删除后仍可追溯当时是谁',
  `module` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '业务模块：发布管理/数据库管理/用户管理/配置管理/任务管理/安全认证',
  `operation_type` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '动作类型：CREATE/UPDATE/DELETE/EXECUTE/CANCEL/ROLLBACK/STATUS/RESET/SYNC/UPLOAD/LOGIN/LOGOUT/SYSTEM',
  `operation_desc` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '动作描述，如新建发布申请、执行数据库脚本',
  `target_type` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '目标对象类型，如 ReleaseApplication/DatabaseConfig',
  `target_id` varchar(128) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '目标主键，批量操作存逗号分隔的 ID 串',
  `target_name` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '目标名称快照，如配置名、应用名、发布单号',
  `detail` text COLLATE utf8mb4_unicode_ci COMMENT '脱敏后的操作摘要 JSON 或文本，单条最长 4000 字符',
  `request_uri` varchar(255) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '接口路径',
  `request_method` varchar(8) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT 'HTTP 方法',
  `ip` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '来源 IP',
  `trace_id` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '与 RequestLogFilter 访问日志关联的追踪标识',
  `status` varchar(16) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '操作结果：SUCCESS/FAIL',
  `error_message` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '失败原因，已脱敏且不含堆栈、连接串或密码',
  `duration_ms` bigint DEFAULT NULL COMMENT '业务方法耗时，单位毫秒',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除；审计日志恒为 0',
  PRIMARY KEY (`id`),
  KEY `idx_operation_log_time` (`operation_time`) COMMENT '按操作时间倒序分页索引',
  KEY `idx_operation_log_operator` (`operator_user_id`,`operation_time`) COMMENT '按操作人查询索引',
  KEY `idx_operation_log_target` (`target_type`,`target_id`) COMMENT '按目标对象查询完整生命周期索引',
  KEY `idx_operation_log_module` (`module`,`operation_time`) COMMENT '按业务模块筛选索引',
  KEY `idx_operation_log_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=6 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='操作日志表：记录用户与系统自动动作产生的业务操作流水';


-- ----------------------------
-- 20. sys_user 系统用户表
-- ----------------------------
CREATE TABLE `sys_user` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `username` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '登录账号，系统内唯一',
  `password_hash` varchar(100) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT 'BCrypt 密码哈希值，禁止保存明文密码',
  `display_name` varchar(64) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '用户显示名称',
  `role_code` varchar(32) COLLATE utf8mb4_unicode_ci NOT NULL DEFAULT 'ADMIN' COMMENT '角色编码，预留后续角色权限扩展',
  `status` tinyint NOT NULL DEFAULT '1' COMMENT '账号状态：1-启用，0-禁用',
  `last_login_at` datetime DEFAULT NULL COMMENT '最近一次登录成功时间',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_sys_user_username` (`username`) COMMENT '登录账号唯一索引',
  KEY `idx_sys_user_status` (`status`) COMMENT '账号状态查询索引',
  KEY `idx_sys_user_delete_flag` (`delete_flag`) COMMENT '逻辑删除标记查询索引'
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='系统用户表';


-- ----------------------------
-- 21. system_config 全局系统配置表
-- ----------------------------
CREATE TABLE `system_config` (
  `id` bigint NOT NULL AUTO_INCREMENT COMMENT '主键',
  `config_key` varchar(128) COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '全局配置键，例如 BUILD_WORKSPACE_ROOT',
  `config_value` text COLLATE utf8mb4_unicode_ci NOT NULL COMMENT '非敏感全局配置值',
  `description` varchar(500) COLLATE utf8mb4_unicode_ci DEFAULT NULL COMMENT '配置说明',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `create_user_id` bigint NOT NULL DEFAULT '0' COMMENT '创建人用户主键：0-系统用户',
  `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  `update_user_id` bigint NOT NULL DEFAULT '0' COMMENT '更新人用户主键：0-系统用户',
  `delete_flag` tinyint NOT NULL DEFAULT '0' COMMENT '逻辑删除标记：0-未删除，1-已删除',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_system_config_key_delete` (`config_key`,`delete_flag`),
  KEY `idx_system_config_delete_flag` (`delete_flag`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='全局系统配置表';
