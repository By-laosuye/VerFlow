package com.laosuye.verflow.modules.release.service;

/**
 * 发布说明生成的输入上下文。
 * 只包含生成所需的只读信息，不含仓库地址、凭证或主机登录信息。
 *
 * @param applicationName 应用名称，可为空
 * @param environmentName 环境名称，可为空
 * @param hostCount 本次计划发布的主机数量
 * @param commitRange 提交范围
 * @author laosuye
 */
public record ReleaseNoteContext(
        String applicationName,
        String environmentName,
        int hostCount,
        GitCommitRange commitRange) {
}
