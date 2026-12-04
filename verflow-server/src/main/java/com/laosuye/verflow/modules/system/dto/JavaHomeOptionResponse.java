package com.laosuye.verflow.modules.system.dto;

/**
 * 本机可用的 JDK 选项。
 *
 * @param javaHome JDK 安装目录绝对路径
 * @param javaMajorVersion 主版本号
 * @param versionLine java -version 的输出摘要，便于用户辨识发行版
 * @author laosuye
 */
public record JavaHomeOptionResponse(String javaHome, int javaMajorVersion, String versionLine) {
}
