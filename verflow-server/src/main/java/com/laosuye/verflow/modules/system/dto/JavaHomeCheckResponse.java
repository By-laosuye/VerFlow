package com.laosuye.verflow.modules.system.dto;

/**
 * 构建 JDK 路径检测返回数据。
 *
 * @param javaHome 检测通过后的规范化绝对路径
 * @param javaMajorVersion 该 JDK 的主版本号，例如 8、17、21
 * @param message 检测结果说明
 * @author laosuye
 */
public record JavaHomeCheckResponse(String javaHome, int javaMajorVersion, String message) {
}
