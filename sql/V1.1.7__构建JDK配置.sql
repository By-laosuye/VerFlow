-- 作者：laosuye
-- 用途：为构建配置增加可选的 JDK 安装目录，支持按项目覆盖全局默认构建 JDK。
-- 前置条件：已创建 MySQL 8 数据库 verflow，且已执行 V1.0.4 应用代码与构建配置模块脚本。
-- 关键逻辑：jdk_home 允许为空。为空时构建执行使用全局配置项 BUILD_JAVA_HOME；
--          全局配置同样为空时，沿用平台服务进程自身的 JAVA_HOME（即本次改造前的行为）。
--          构建执行时只把该路径的 bin 目录注入子进程 JAVA_HOME/PATH，不影响 VerFlow 服务自身的运行 JDK。
-- 影响范围：仅追加 build_config.jdk_home 列，不修改存量数据，历史构建配置默认继承全局构建 JDK。
-- 回滚方式：ALTER TABLE build_config DROP COLUMN jdk_home;

ALTER TABLE build_config
    ADD COLUMN jdk_home VARCHAR(512) NULL COMMENT '本构建配置使用的 JDK 安装目录绝对路径，留空继承全局构建 JDK'
        AFTER build_tool;
