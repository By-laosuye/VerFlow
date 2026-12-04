package com.laosuye.verflow.modules.deployment.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 平台生成启动脚本的参数集合。
 * JAR 与 WAR 共用同一套参数：启动参数统一由一个 JVM 参数串承载，
 * Spring Profile、服务端口等不再单独建模，直接写作 -D 参数即可，避免同一含义出现多处配置。
 * 两类应用的差异只体现在启动方式：JAR 直接启动 java 进程，WAR 重启外部 Tomcat 容器。
 * 停止进程统一按命令行匹配，不落 PID 文件，因此没有 PID 相关参数。
 * 旧版本快照中已删除的字段（javaBin、springProfile、injectHealthPort）由注解忽略，避免解析失败。
 *
 * @param flavor 脚本形态：JAVA_PROCESS-独立 Java 进程，TOMCAT_CONTAINER-外部 Tomcat 容器
 * @param javaHome JDK 根目录，留空表示沿用目标主机 PATH（JAR）或容器自身配置（WAR）
 * @param jvmOpts JVM 参数，空格分隔；JAR 写入 JVM_OPTS，WAR 写入 JAVA_OPTS
 * @param stopWaitSeconds 停止等待秒数，超时后强制结束
 * @param catalinaHome 容器安装根目录绝对路径，仅 WAR 使用
 * @param startupScript 容器启动脚本，相对 catalinaHome，仅 WAR 使用
 * @param shutdownScript 容器停止脚本，相对 catalinaHome，仅 WAR 使用
 * @author laosuye
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record DeploymentScriptConfig(String flavor, String javaHome, String jvmOpts, Integer stopWaitSeconds,
        String catalinaHome, String startupScript, String shutdownScript) { }
